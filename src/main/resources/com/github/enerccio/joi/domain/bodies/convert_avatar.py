"""
Converts the FBX of an avatar (a VRChat one above all) into a VRM 1.0 model, headless in Blender with the "VRM format"
add-on (extensions.blender.org, id vrm). Joi's server runs it (ModelConversionService):

    Blender -b --factory-startup --python convert_avatar.py -- <config.json>

The config (JSON) names the files and what to change; everything but the files has a default:

    fbx            the FBX to convert
    output         where the VRM goes
    report         where the report goes (JSON, written after each step, so a failed run still tells what it found)
    name, author   the VRM's meta
    unityMeta      the FBX's .meta from Unity: its humanoid mapping (else the add-on guesses the bones)
    materialsJson  the Unity materials: {key: {name, file, textures: {property: path}, colors, floats}}
    textureDir     what the texture paths are relative to
    materialMap    {FBX material: key of a Unity material} (else matched by name)
    meshMaterials  [{id or name, slots: {slot: key of a Unity material}, weights: {number of a shape key: 0 to 100}}]: what the meshes
                   wear on the avatar in Unity, before materialMap, and how their shape keys stand; id is the one Unity gave the mesh's
                   renderer, mesh the one it gave the mesh. The weights with a name are all that are not 0, with an id those that differ
                   from the FBX's; hidden, with a name: switched off there
    hiddenInUnity  the ids of the objects and renderers that are switched off, for the meshes with an id
    meshesComplete whether a mesh that meshMaterials does not have was deleted from the avatar in Unity (false)
    maxTextureSize textures are scaled down to it (2048)
    removeMeshes   meshes to leave out (the user's choice: props, alternative outfits)
    faceMesh       the mesh with the face keys (else the one with the most viseme and blink keys)
    bakeShapeKeys  {mesh: [keys]} made part of the mesh
    dropShapeKeys  patterns of keys to delete
    dropShapeKeyParts  keys to delete: names or parts of names, any case
    presetExpressions, customExpressions  {expression: [keys of the face mesh]} (else the moods are found by name)
    pruneShapeKeys keep only the keys expressions use and the toggles (true)

Meshes with a negative scale get it applied, since VRM 1.0 allows none.

What is left out is the user's choice (removeMeshes, dropShapeKeys, bakeShapeKeys); nothing is filtered on its own.

What it does not carry over: the Poiyomi look (only the color, normal and emission textures go into MToon), PhysBones,
VRCFury, contacts, particles and animator states. Spring bones are not made here: Joi writes them into the VRM
afterwards (SpringBones, guessed from the bones' names and changed by the user).
"""
import importlib
import json
import re
import sys
import traceback

import addon_utils
import bpy
import numpy as np
from mathutils import Matrix

ADDON = "bl_ext.blender_org.vrm"

# shape keys that show or hide a part ("Hide Halo", "Side Bangs Off", "Nail Remove"): toggles the body can switch,
# kept by the pruning; a key that shrinks its part to nothing is one too, whatever its name (find_hide_keys)
TOGGLE_KEYS = re.compile(r"\b(hide|remove|off|toggle)\b", re.IGNORECASE)

# what is left of a part (the length of its edges) when a shape key hides it by shrinking it
SHRUNK = 0.1

# the moods of VRM, found by the names of the face keys when the config gives none
MOOD_KEYS = {
    "happy": [r"smile", r"happy", r"joy", r"\^\^"],
    "angry": [r"ang(ry|er)", r"mad\b", r"rage"],
    "sad": [r"\bsad", r"sorrow", r"cry"],
    "relaxed": [r"relax", r"calm", r"sleepy", r"content"],
    "surprised": [r"surpris", r"shock", r"wow"],
}

report = {"meshes": [], "materials": [], "expressions": [], "humanoidMissing": [], "warnings": [], "triangles": 0}


def log(*args):
    print("[convert]", *args, flush=True)


def warn(text):
    report["warnings"].append(text)
    log("WARNING", text)


def write_report(cfg):
    if cfg.get("report"):
        with open(cfg["report"], "w", encoding="utf-8") as f:
            json.dump(report, f, indent=1)


def load_config():
    path = sys.argv[sys.argv.index("--") + 1]
    with open(path, encoding="utf-8") as f:
        return json.load(f)



def enable_vrm_addon():
    """Enables the VRM add-on, or fails saying why. addon_utils.enable does not raise when the add-on can't be loaded (it
    returns None and prints the error), and bpy.ops answers any name, so neither tells by itself: what the add-on registers
    on an armature does."""
    errors = []
    try:
        module = addon_utils.enable(ADDON, default_set=True, handle_error=errors.append)
    except Exception as e:
        module = None
        errors.append(e)
    if module is None or not hasattr(bpy.types.Armature, "vrm_addon_extension"):
        if errors:
            why = "%s: %s" % (type(errors[-1]).__name__, errors[-1])
        elif module is None:
            why = "it is not installed for this Blender and user folder"
        else:
            why = "it was loaded but did not register its properties"
        raise RuntimeError("the VRM add-on (VRM format, extensions.blender.org) could not be loaded in Blender %s "
                           "(user folder %s): %s" % (bpy.app.version_string, bpy.utils.resource_path("USER"), why))


def has_operator(group, name):
    """Whether the operator exists: bpy.ops.<group>.<name> is there for any name, its RNA type only for a real one."""
    try:
        getattr(getattr(bpy.ops, group), name).get_rna_type()
        return True
    except (KeyError, AttributeError):
        return False

def triangles(obj):
    return sum(len(p.vertices) - 2 for p in obj.data.polygons)


def import_fbx(path):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    enable_vrm_addon()
    if not has_operator("export_scene", "vrm"):
        raise RuntimeError("the VRM add-on in this Blender can't export VRM: update it")
    bpy.ops.import_scene.fbx(filepath=path)
    armatures = [o for o in bpy.data.objects if o.type == "ARMATURE"]
    if not armatures:
        raise RuntimeError("the FBX has no armature: it is not an avatar")
    # props and helpers can bring their own small armature: the avatar's is the one with the most bones
    armatures.sort(key=lambda a: len(a.data.bones), reverse=True)
    if len(armatures) > 1:
        warn("the FBX has %d armatures; the one with the most bones (%s) is the avatar" % (len(armatures), armatures[0].name))
    return armatures[0]


def describe_meshes(remove):
    for obj in bpy.data.objects:
        if obj.type != "MESH":
            continue
        keys = obj.data.shape_keys
        report["meshes"].append({
            "name": obj.name,
            "triangles": triangles(obj),
            "shapeKeys": len(keys.key_blocks) - 1 if keys else 0,
            "materials": [s.material.name for s in obj.material_slots if s.material],
            "shapeKeyNames": [kb.name for kb in keys.key_blocks[1:]] if keys else [],
            "removed": obj.name in remove,
        })


def remove_meshes(names):
    for obj in list(bpy.data.objects):
        if obj.type == "MESH" and obj.name in names:
            log("removed mesh", obj.name)
            bpy.data.objects.remove(obj, do_unlink=True)


def bake_shape_key(obj, key_name):
    """
    Makes the shape key part of the mesh: the basis moves by the key's offset and every other key keeps its own offset on
    top of the new basis. Used for keys like "hide this part" that must always be on.
    """
    keys = obj.data.shape_keys.key_blocks
    key = keys.get(key_name)
    if key is None:
        return
    basis = keys[0]
    delta = [key.data[i].co - basis.data[i].co for i in range(len(basis.data))]
    for kb in keys:
        if kb == key:
            continue
        for i, d in enumerate(delta):
            kb.data[i].co += d
    for i, v in enumerate(obj.data.vertices):
        v.co = basis.data[i].co
    obj.shape_key_remove(key)
    log("baked", obj.name, key_name)


def clean_shape_keys(cfg):
    drop = [re.compile(p, re.IGNORECASE) for p in cfg.get("dropShapeKeys", [])]
    parts = [p.lower() for p in cfg.get("dropShapeKeyParts", []) if p]
    for obj in bpy.data.objects:
        if obj.type != "MESH" or obj.data.shape_keys is None:
            continue
        for key_name in cfg.get("bakeShapeKeys", {}).get(obj.name, []):
            bake_shape_key(obj, key_name)
        removed = 0
        for kb in list(obj.data.shape_keys.key_blocks)[1:]:
            # the separators ("Eye -------") carry nothing
            if any(p in kb.name.lower() for p in parts) or any(p.search(kb.name) for p in drop) or re.fullmatch(r"[^A-Za-z0-9]*|.*[-—]{5,}.*", kb.name):
                obj.shape_key_remove(kb)
                removed += 1
        if removed:
            log("dropped", removed, "shape keys of", obj.name)


def apply_negative_scales():
    """
    Mirrored meshes (a part modelled on one side and scaled by -1 for the other) get their scale into the mesh: VRM 1.0 allows no
    negative scale. The faces are turned round again, since the mirror turns them inside out, and what hangs on the mesh stays in place.
    """
    for obj in bpy.data.objects:
        if obj.type != "MESH" or min(obj.scale) >= 0:
            continue
        scale = Matrix.Diagonal(obj.scale).to_4x4()
        mirrored = scale.determinant() < 0
        if obj.data.users > 1:
            obj.data = obj.data.copy()
        mesh = obj.data
        # the shading normals of the FBX by face and vertex (turning a face round changes the order of its corners): the transform bends them
        normals = None
        if mesh.has_custom_normals:
            turn = scale.to_3x3().inverted_safe().transposed()
            corners = mesh.corner_normals
            normals = [{mesh.loops[i].vertex_index: (turn @ corners[i].vector).normalized() for i in p.loop_indices} for p in mesh.polygons]
        mesh.transform(scale, shape_keys=True)
        if mirrored:
            mesh.flip_normals()
        if normals is not None:
            custom = [None] * len(mesh.loops)
            for p, of_vertex in zip(mesh.polygons, normals):
                for i in p.loop_indices:
                    custom[i] = of_vertex[mesh.loops[i].vertex_index]
            mesh.normals_split_custom_set(custom)
        obj.scale = (1, 1, 1)
        for child in obj.children:
            child.matrix_parent_inverse = scale @ child.matrix_parent_inverse
        log("applied the negative scale of", obj.name)
    bpy.context.view_layer.update()


def export_errors(arm):
    """Why the add-on refuses the export: it only says so in its window, and headless there is none."""
    try:
        validator = importlib.import_module(ADDON + ".editor.validation").WM_OT_vrm_validator
        states = []
        original = validator.set_error_collection
        validator.set_error_collection = staticmethod(lambda collection, state: states.append(state))
        try:
            validator.detect_errors(bpy.context, None, arm.name)
        finally:
            validator.set_error_collection = original
        return [message for state in states for message in state.error_messages]
    except Exception as e:
        # inside the add-on: another version of it may be made differently
        log("the add-on's reasons could not be read:", e)
        return []


def linear(value):
    """A color channel of Unity (sRGB) as glTF counts it."""
    value = min(max(value, 0.0), 1.0)
    return value / 12.92 if value <= 0.04045 else ((value + 0.055) / 1.055) ** 2.4


# _Mode of Poiyomi and the standard shader: cut-out, and those that let through what is behind (fade, transparent). Poiyomi's
# TransClipping hides what is behind it like a cut-out, with soft edges: a face or hair has it, and blended, without the depth glTF does
# not write then, it would show the inside of the head
TRANS_CLIPPING = 9.0
CUTOUT = (1.0, TRANS_CLIPPING)
SEE_THROUGH = (2.0, 3.0)


def tint_nodes(mat, tint, alpha):
    """
    Multiplies the color and the alpha the shader gets by the material's color, in nodes the glTF exporter reads as its base color
    factor: a material the add-on does not export as MToon has it only in them.
    """
    nodes, links = mat.node_tree.nodes, mat.node_tree.links
    bsdf = next((n for n in nodes if n.type == "BSDF_PRINCIPLED"), None)
    if bsdf is None:
        return
    color_in, alpha_in = bsdf.inputs["Base Color"], bsdf.inputs["Alpha"]
    if not color_in.is_linked:
        color_in.default_value = (*tint, 1.0)
    elif tint != (1.0, 1.0, 1.0):
        source = color_in.links[0].from_socket
        mix = nodes.new("ShaderNodeMix")
        mix.data_type = "RGBA"
        mix.blend_type = "MULTIPLY"
        mix.inputs["Factor"].default_value = 1.0
        inputs = [i for i in mix.inputs if i.type == "RGBA"]
        inputs[1].default_value = (*tint, 1.0)
        links.new(source, inputs[0])
        links.new(next(o for o in mix.outputs if o.type == "RGBA"), color_in)
    if not alpha_in.is_linked:
        alpha_in.default_value = alpha
    elif alpha != 1.0:
        source = alpha_in.links[0].from_socket
        times = nodes.new("ShaderNodeMath")
        times.operation = "MULTIPLY"
        times.inputs[1].default_value = alpha
        links.new(source, times.inputs[0])
        links.new(times.outputs[0], alpha_in)


def pixels(img):
    values = np.empty(len(img.pixels), dtype=np.float32)
    img.pixels.foreach_get(values)
    return values.reshape(img.size[1], img.size[0], -1)


def masked_image(base, mask, floats):
    """
    A copy of the texture with Poiyomi's alpha mask in its alpha (glTF has no mask of its own), as the shader counts it; white with the
    mask alone when the material has no texture. None when the material does not use the mask.
    """
    mode = floats.get("_MainAlphaMaskMode", 2.0)
    if mode not in (1.0, 2.0, 3.0, 4.0):
        return None
    strength, offset, invert = floats.get("_AlphaMaskBlendStrength", 1.0), floats.get("_AlphaMaskValue", 0.0), floats.get("_AlphaMaskInvert", 0.0)
    name = "%s + %s %s" % (base.name if base else "", mask.name, (mode, strength, offset, invert))
    made = next((i for i in bpy.data.images if i.get("joi_masked") == name), None)
    if made is not None:
        return made
    source = mask
    if base is not None and tuple(mask.size) != tuple(base.size):
        source = mask.copy()
        source.scale(*base.size)
    alpha = np.clip(pixels(source)[:, :, 0] * strength + (-offset if invert else offset), 0, 1)
    if source is not mask:
        bpy.data.images.remove(source)
    if invert:
        alpha = 1 - alpha
    out = np.ones((*alpha.shape, 4), dtype=np.float32)
    if base is not None:
        own = pixels(base)
        out[:, :, :min(4, own.shape[2])] = own[:, :, :4]
    if mode == 1.0:
        out[:, :, 3] = alpha
    elif mode == 2.0:
        out[:, :, 3] *= alpha
    elif mode == 3.0:
        out[:, :, 3] = np.clip(out[:, :, 3] + alpha, 0, 1)
    else:
        out[:, :, 3] = np.clip(out[:, :, 3] - alpha, 0, 1)
    made = bpy.data.images.new((base or mask).name + " masked", alpha.shape[1], alpha.shape[0], alpha=True)
    made["joi_masked"] = name
    made.pixels.foreach_set(out.ravel())
    made.update()
    made.pack()
    return made


def setup_material(mat, spec, tex_dir):
    mat.use_nodes = True
    nodes, links = mat.node_tree.nodes, mat.node_tree.links
    bsdf = next((n for n in nodes if n.type == "BSDF_PRINCIPLED"), None)
    if bsdf is None:
        bsdf = nodes.new("ShaderNodeBsdfPrincipled")
    floats = spec.get("floats", {})

    def image_node(rel, non_color=False):
        try:
            img = bpy.data.images.load(tex_dir + "/" + rel, check_existing=True)
        except Exception:
            warn("texture not readable: " + rel)
            return None
        if non_color:
            img.colorspace_settings.name = "Non-Color"
        node = nodes.new("ShaderNodeTexImage")
        node.image = img
        return node

    textures = spec.get("textures", {})
    # the FBX import leaves an emission color on some materials; without an emission map MToon makes them glow white
    bsdf.inputs["Emission Strength"].default_value = 0.0
    bsdf.inputs["Emission Color"].default_value = (0, 0, 0, 1)
    base_image = None
    mode = 0 if floats.get("_AlphaForceOpaque") else floats.get("_Mode", 0)
    tex = image_node(textures["_MainTex"]) if "_MainTex" in textures else None
    if "_AlphaMask" in textures and mode in CUTOUT + SEE_THROUGH:
        mask = image_node(textures["_AlphaMask"])
        if mask is not None:
            image = mask.image
            nodes.remove(mask)
            if image.size[0] and (tex is None or tex.image.size[0]):
                image = masked_image(tex.image if tex else None, image, floats)
                if image is not None:
                    if tex is None:
                        tex = nodes.new("ShaderNodeTexImage")
                    tex.image = image
    if tex is not None:
        base_image = tex.image
        links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
        if mode in CUTOUT + SEE_THROUGH:
            links.new(tex.outputs["Alpha"], bsdf.inputs["Alpha"])
    if "_BumpMap" in textures:
        tex = image_node(textures["_BumpMap"], non_color=True)
        if tex is not None:
            normal = nodes.new("ShaderNodeNormalMap")
            links.new(tex.outputs["Color"], normal.inputs["Color"])
            links.new(normal.outputs["Normal"], bsdf.inputs["Normal"])
    has_emission = False
    if floats.get("_EnableEmission") and "_EmissionMap" in textures:
        tex = image_node(textures["_EmissionMap"])
        if tex is not None:
            links.new(tex.outputs["Color"], bsdf.inputs["Emission Color"])
            bsdf.inputs["Emission Strength"].default_value = 1.0
            has_emission = True

    bpy.ops.vrm.convert_material_to_mtoon1(material_name=mat.name)
    mt = mat.vrm_addon_extension.mtoon1
    if mode in CUTOUT:
        mt.alpha_mode = "MASK"
        # the soft edge of TransClipping is cut in its middle
        mt.alpha_cutoff = max(floats.get("_Cutoff", 0.5), 0.5) if mode == TRANS_CLIPPING else floats.get("_Cutoff", 0.5)
    elif mode in SEE_THROUGH:
        mt.alpha_mode = "BLEND"
    mt.double_sided = floats.get("_Cull", 2.0) == 0.0
    if not has_emission:
        mt.emissive_factor = (0.0, 0.0, 0.0)
    toon = mt.extensions.vrmc_materials_mtoon
    if base_image is not None:
        # the shade is the lit color darkened by shade_color_factor, not a flat color
        toon.shade_multiply_texture.index.source = base_image
    tint = (1.0, 1.0, 1.0)
    color = spec.get("colors", {}).get("_Color")
    if color:
        tint = tuple(linear(c) for c in color[:3])
        alpha = min(max(color[3], 0.0), 1.0) if mode in SEE_THROUGH else 1.0
        mt.pbr_metallic_roughness.base_color_factor = (*tint, alpha)
        if not mt.enabled:
            tint_nodes(mat, tint, alpha)
    toon.shade_color_factor = tuple(shade * c for shade, c in zip((0.72, 0.68, 0.78), tint))
    toon.shading_toony_factor = 0.85
    toon.parametric_rim_color_factor = (0.25, 0.9, 1.0)
    toon.parametric_rim_fresnel_power_factor = 4.0
    toon.parametric_rim_lift_factor = 0.05
    return base_image is not None


def downscale_images(max_size):
    """VRChat textures are often 4K or 8K; a web renderer drawing 66 views of the model needs less."""
    for img in bpy.data.images:
        w, h = img.size
        if max(w, h) > max_size:
            f = max_size / max(w, h)
            img.scale(max(1, int(w * f)), max(1, int(h * f)))
            log("scaled", img.name, (w, h), "->", tuple(img.size))


def normalized(name):
    """'M_Switchblades' -> 'switchblade': what a material's name has in common with its Unity material."""
    name = re.sub(r"^(m|mat|material)[_ ]", "", name.strip(), flags=re.IGNORECASE)
    name = re.sub(r"[^a-z0-9]", "", name.lower())
    return name[:-1] if len(name) > 3 and name.endswith("s") else name


def match_by_name(fbx_name, unity):
    """The Unity material for an FBX material without a mapping: the same name, else one name containing the other."""
    wanted = normalized(fbx_name)
    if not wanted:
        return None
    exact = [k for k, spec in unity.items() if normalized(spec.get("name", "")) == wanted]
    if exact:
        return exact[0]
    near = [k for k, spec in unity.items()
            if normalized(spec.get("name", "")) and (wanted in normalized(spec["name"]) or normalized(spec["name"]) in wanted)]
    near.sort(key=lambda k: abs(len(normalized(unity[k]["name"])) - len(wanted)))
    return near[0] if near else None


MASK64 = (1 << 64) - 1


def xxhash64(data):
    """The 64-bit xxHash (seed 0), which Python does not come with."""
    p1, p2, p3, p4, p5 = (11400714785074694791, 14029467366897019727, 1609587929392839161, 9650029242287828579, 2870177450012600261)

    def turn(x, bits):
        return ((x << bits) | (x >> (64 - bits))) & MASK64

    def mix(acc, lane):
        return (turn((acc + lane * p2) & MASK64, 31) * p1) & MASK64

    def number(at, size):
        return int.from_bytes(data[at:at + size], "little")

    at, length = 0, len(data)
    if length >= 32:
        lanes = [(p1 + p2) & MASK64, p2, 0, -p1 & MASK64]
        while at <= length - 32:
            for i in range(4):
                lanes[i] = mix(lanes[i], number(at, 8))
                at += 8
        value = (turn(lanes[0], 1) + turn(lanes[1], 7) + turn(lanes[2], 12) + turn(lanes[3], 18)) & MASK64
        for lane in lanes:
            value = ((value ^ mix(0, lane)) * p1 + p4) & MASK64
    else:
        value = p5
    value = (value + length) & MASK64
    while at + 8 <= length:
        value = (turn(value ^ mix(0, number(at, 8)), 27) * p1 + p4) & MASK64
        at += 8
    if at + 4 <= length:
        value = (turn(value ^ (number(at, 4) * p1 & MASK64), 23) * p2 + p3) & MASK64
        at += 4
    while at < length:
        value = (turn(value ^ (data[at] * p5 & MASK64), 11) * p1) & MASK64
        at += 1
    value = ((value ^ (value >> 33)) * p2) & MASK64
    value = ((value ^ (value >> 29)) * p3) & MASK64
    return value ^ (value >> 32)


def unity_id(text):
    """The id Unity gives a part of an FBX (fileIdsGeneration 2 of the model importer): a hash of its kind and its path or name."""
    value = xxhash64(text.encode("utf-8"))
    return str(value - (1 << 64) if value >> 63 else value)


def plain_name(obj):
    """The name without the mark Blender puts on one it has twice (".001"), unless that is the name of another mesh."""
    name = re.sub(r"\.\d{3}$", "", obj.name)
    other = bpy.data.objects.get(name)
    return obj.name if other is not None and other.type == "MESH" else name


def unity_paths(obj):
    """
    The paths the mesh can have in the FBX as Unity sees it: Blender puts a skinned mesh under its armature, so it is tried with and
    without what it is under.
    """
    chain = []
    parent = obj.parent
    while parent is not None:
        chain.insert(0, parent.name)
        parent = parent.parent
    return ["%s%s" % (root, "/".join(chain[start:] + [name])) for name in dict.fromkeys((obj.name, plain_name(obj)))
            for start in range(len(chain) + 1) for root in ("//RootNode/root/", "//RootNode/")]


def unity_renderer_ids(obj):
    """The ids Unity can have given the renderer of the mesh."""
    return {unity_id("Type:%s->%s/%s0" % (kind, path, kind)) for path in unity_paths(obj) for kind in ("SkinnedMeshRenderer", "MeshRenderer")}


def slots_as_in_unity(obj):
    """The material slots in the order Unity numbers them: as the faces first use them, without those no face uses."""
    indices = [0] * len(obj.data.polygons)
    obj.data.polygons.foreach_get("material_index", indices)
    return [i for i in dict.fromkeys(indices) if i < len(obj.material_slots)]


def unity_mesh(cfg, obj):
    """What the avatar in Unity tells of the mesh, None when nothing."""
    entries = cfg.get("meshMaterials") or []
    for name in (obj.name, plain_name(obj)):
        for entry in entries:
            if entry.get("name") == name:
                return entry
    if any(entry.get("mesh") for entry in entries):
        # renamed in Unity
        ids = {unity_id("Type:Mesh->%s0" % name) for name in (obj.name, plain_name(obj))}
        return next((entry for entry in entries if entry.get("mesh") in ids), None)
    by_id = {e["id"]: e for e in entries if e.get("id")}
    return next((by_id[i] for i in unity_renderer_ids(obj) if i in by_id), None) if by_id else None


def mark_hidden(cfg):
    """
    Marks the meshes that are switched off on the avatar in Unity, in what the glTF keeps of their nodes: Joi starts the model without
    them (ModelCapabilities). They stay in the VRM, to be switched on.
    """
    switched_off = set(cfg.get("hiddenInUnity") or [])
    meshes = [o for o in bpy.data.objects if o.type == "MESH"]
    hidden, known = [], 0
    for obj in meshes:
        entry = unity_mesh(cfg, obj)
        known += entry is not None
        if switched_off:
            ids = unity_renderer_ids(obj) | {unity_id("Type:GameObject->%s0" % path) for path in unity_paths(obj)}
            off = bool(ids & switched_off)
        else:
            off = entry["hidden"] if entry and "hidden" in entry else entry is None and bool(cfg.get("meshesComplete"))
        if off:
            hidden.append(obj)
    # none known: another FBX's avatar; all off: the author switched off something above them
    if len(hidden) == len(meshes) or (cfg.get("meshesComplete") and not known):
        return
    for obj in hidden:
        obj["joi_hidden"] = True
    if hidden:
        log("switched off in Unity:", ", ".join(o.name for o in hidden))


def set_shape_keys(cfg):
    """Gives the shape keys the weights they have on the avatar in Unity; Unity numbers them as the FBX does, so before any is removed."""
    for obj in bpy.data.objects:
        if obj.type != "MESH" or obj.data.shape_keys is None:
            continue
        entry = unity_mesh(cfg, obj)
        if entry is None or "weights" not in entry:
            continue
        keys = obj.data.shape_keys.key_blocks[1:]
        if entry.get("name"):
            for kb in keys:
                kb.value = 0
        for number, weight in entry["weights"].items():
            if int(number) < len(keys):
                keys[int(number)].value = min(max(weight / 100, 0), 1)


def bake_weight(obj, kb):
    """
    Makes what the shape key does at its weight part of the mesh, and its weight 0. The key still ends where it did, so an expression that
    takes it to 1 looks the same; the other keys keep their offsets.
    """
    if kb.value == 0:
        return
    keys = obj.data.shape_keys.key_blocks

    def read(points):
        values = np.empty(len(points) * 3, dtype=np.float32)
        points.foreach_get("co", values)
        return values

    delta = (read(kb.data) - read(keys[0].data)) * kb.value
    for other in keys:
        if other != kb:
            other.data.foreach_set("co", read(other.data) + delta)
    obj.data.vertices.foreach_set("co", read(keys[0].data))
    log("kept", obj.name, kb.name, "at", round(kb.value, 2))
    kb.value = 0


def wear_mesh_materials(cfg, unity):
    """
    Gives the meshes the materials they wear on the avatar in Unity. The materials are new ones: two meshes that share one in the FBX can
    wear different ones. Returns {material: key of the Unity material}.
    """
    entries = cfg.get("meshMaterials") or []
    made = {}
    found = 0
    for obj in bpy.data.objects:
        if obj.type != "MESH" or not entries:
            continue
        entry = unity_mesh(cfg, obj)
        if entry is None:
            continue
        found += 1
        if obj.data.users > 1:
            obj.data = obj.data.copy()
        for number, index in enumerate(slots_as_in_unity(obj)):
            key = entry["slots"].get(str(number))
            if key not in unity:
                continue
            if key not in made:
                made[key] = bpy.data.materials.new(unity[key].get("name") or "Material")
            obj.material_slots[index].material = made[key]
    if entries:
        log("meshes with their materials from the avatar in Unity:", found)
        if not found:
            warn("the materials of the avatar in Unity fit no mesh of the FBX: they were matched by name")
    return {material: key for key, material in made.items()}


def setup_materials(cfg):
    unity = {}
    if cfg.get("materialsJson"):
        with open(cfg["materialsJson"], encoding="utf-8") as f:
            unity = json.load(f)
    mapping = cfg.get("materialMap", {})
    worn = wear_mesh_materials(cfg, unity)
    # a slot no face uses is not exported
    used = {o.material_slots[i].material for o in bpy.data.objects if o.type == "MESH" for i in slots_as_in_unity(o)} - {None}
    for mat in sorted(used, key=lambda m: m.name):
        key = worn.get(mat)
        how = "avatar"
        if key is None:
            key = mapping.get(mat.name)
            how = "meta"
        if key not in unity:
            key = match_by_name(mat.name, unity)
            how = "name"
        if key is None:
            report["materials"].append({"name": mat.name, "unity": None, "textured": False})
            warn("no Unity material for " + mat.name + ": it keeps the FBX's own")
            try:
                bpy.ops.vrm.convert_material_to_mtoon1(material_name=mat.name)
            except Exception:
                pass
            continue
        textured = setup_material(mat, unity[key], cfg.get("textureDir", "."))
        # how the author coloured it: the viewer colours the material so, nothing is painted into the texture
        report["materials"].append({"name": mat.name, "unity": unity[key].get("name"), "by": how, "textured": textured,
                                    "alpha": mat.vrm_addon_extension.mtoon1.alpha_mode, "color": unity[key].get("color"),
                                    "adjustable": bool(unity[key].get("adjustable"))})
        log("material", mat.name, "<-", unity[key].get("name"), "(" + how + ")")


def unity_to_vrm_bone(human_name):
    """
    "LeftUpperArm" -> "left_upper_arm", "Left Thumb Proximal" -> "left_thumb_metacarpal". Unity counts the thumb from
    the proximal, VRM from the metacarpal.
    """
    words = re.findall(r"[A-Z][a-z]*", human_name.replace(" ", ""))
    name = "_".join(w.lower() for w in words)
    if "_thumb_" in name:
        name = name.replace("proximal", "metacarpal").replace("intermediate", "proximal")
    return name


def read_unity_humanoid(meta_path):
    """The bone -> human bone pairs of the model importer's humanDescription, the mapping the avatar used in Unity."""
    with open(meta_path, encoding="utf-8") as f:
        text = f.read()
    if "humanDescription:" not in text:
        return []
    text = text[text.index("humanDescription:"):]
    return re.findall(r"- boneName: (.+)\n\s+humanName: (.+)\n", text)


REQUIRED_BONES = ("hips", "spine", "chest", "neck", "head", "left_upper_arm", "left_lower_arm", "left_hand",
                  "right_upper_arm", "right_lower_arm", "right_hand", "left_upper_leg", "left_lower_leg", "left_foot",
                  "right_upper_leg", "right_lower_leg", "right_foot", "left_eye", "right_eye")


def setup_humanoid(arm, cfg):
    hb = arm.data.vrm_addon_extension.vrm1.humanoid.human_bones
    pairs = read_unity_humanoid(cfg["unityMeta"]) if cfg.get("unityMeta") else []
    if pairs:
        for bone, human in pairs:
            prop = getattr(hb, unity_to_vrm_bone(human), None)
            if prop is None:
                log("no VRM bone for", human)
            elif bone.strip() in arm.data.bones:
                prop.node.bone_name = bone.strip()
        log("humanoid from the Unity .meta")
    else:
        bpy.ops.vrm.assign_vrm1_humanoid_human_bones_automatically(armature_object_name=arm.name)
        warn("no humanoid mapping from Unity: the bones were guessed")
    missing = [name for name in REQUIRED_BONES if not getattr(hb, name).node.bone_name]
    report["humanoidMissing"] = missing
    if missing:
        warn("humanoid bones missing: " + ", ".join(missing))


def bind(expression, mesh_name, key_name, weight=1.0):
    obj = bpy.data.objects.get(mesh_name)
    if obj is None or obj.data.shape_keys is None or key_name not in obj.data.shape_keys.key_blocks:
        log("no shape key", mesh_name, key_name)
        return False
    b = expression.morph_target_binds.add()
    b.node.mesh_object_name = mesh_name
    b.index = key_name
    b.weight = weight
    return True


def find_face_mesh(cfg):
    if cfg.get("faceMesh") and bpy.data.objects.get(cfg["faceMesh"]) is not None:
        return cfg["faceMesh"]
    best, best_score = None, -1
    for obj in bpy.data.objects:
        if obj.type != "MESH" or obj.data.shape_keys is None:
            continue
        names = [kb.name.lower() for kb in obj.data.shape_keys.key_blocks]
        score = 1000 * sum(1 for n in names if n.startswith("vrc.v_") or "blink" in n) + len(names)
        if score > best_score:
            best, best_score = obj.name, score
    return best


def region(name):
    """The part of the face a key moves, by its prefix ('Eye - Sad' -> 'eye'), else the whole face."""
    match = re.match(r"\s*([A-Za-z]+)\s*[-_:.]", name)
    return match.group(1).lower() if match else ""


def side_pair(name, names):
    """'Eye - Blink Happy L' -> both it and 'Eye - Blink Happy R' when that exists: a mood moves both eyes."""
    match = re.match(r"(.*?)([ _.])([LR]|Left|Right)$", name)
    if not match:
        return [name]
    other = {"L": "R", "R": "L", "Left": "Right", "Right": "Left"}[match.group(3)]
    sibling = match.group(1) + match.group(2) + other
    return [name, sibling] if sibling in names else [name]


def auto_blink_keys(face):
    """
    Blink by the names of the face keys: one key per eye ('Eye - Blink L', the shortest such), else VRChat's
    'vrc.blink' for both; the eyes alone too.
    """
    obj = bpy.data.objects.get(face)
    if obj is None or obj.data.shape_keys is None:
        return {}
    names = [kb.name for kb in obj.data.shape_keys.key_blocks[1:]]

    def is_blink(n):
        return re.search(r"blink", n, re.IGNORECASE) and not re.search(r"happy|sleepy|sad|angry|wink", n, re.IGNORECASE)

    # a left key and its right one of the same naming ('Eye - Blink L' / 'Eye - Blink R', 'eyeBlinkLeft' / 'eyeBlinkRight')
    pairs = []
    for name in names:
        match = re.match(r"(.*?)(Left|L)$", name)
        if match and is_blink(name):
            right = match.group(1) + ("Right" if match.group(2) == "Left" else "R")
            if right in names:
                pairs.append((name, right))
    # the names that say the part of the face ('Eye - ') first, then the plainest
    pairs.sort(key=lambda pair: (region(pair[0]) == "", len(pair[0])))
    left, right = pairs[0] if pairs else (None, None)
    keys = {}
    if left and right:
        keys["blink"] = [left, right]
        keys["blink_left"] = [left]
        keys["blink_right"] = [right]
    elif "vrc.blink" in names:
        keys["blink"] = ["vrc.blink"]
    return keys


def auto_mood_keys(face):
    """
    For each mood, the face keys whose names say it: in each part of the face (eyes, mouth, brows...) the shortest such
    name (the plain one, not 'smile 2 teeth'), with its other side.
    """
    obj = bpy.data.objects.get(face)
    if obj is None or obj.data.shape_keys is None:
        return {}
    names = [kb.name for kb in obj.data.shape_keys.key_blocks[1:] if not kb.name.lower().startswith("vrc.")]
    moods = {}
    for mood, patterns in MOOD_KEYS.items():
        found = [n for n in names if any(re.search(p, n, re.IGNORECASE) for p in patterns)]
        by_region = {}
        for name in found:
            by_region.setdefault(region(name), []).append(name)
        if len(by_region) > 1:
            # keys without a part of the face (ARKit's 'mouthSmileLeft') only when nothing better says the mood
            by_region.pop("", None)
        keys = []
        for candidates in by_region.values():
            keys.extend(side_pair(min(candidates, key=len), names))
        if keys:
            moods[mood] = keys
    return moods


def setup_expressions(arm, cfg):
    bpy.ops.vrm.assign_vrm1_expressions_from_vrchat(armature_object_name=arm.name)
    expressions = arm.data.vrm_addon_extension.vrm1.expressions
    preset = expressions.preset
    face = find_face_mesh(cfg)
    report["faceMesh"] = face
    if face is None:
        warn("no mesh with face keys: no expressions")
        return
    log("face mesh", face)
    presets = cfg.get("presetExpressions") or {**auto_blink_keys(face), **auto_mood_keys(face)}
    for name, keys in presets.items():
        expression = getattr(preset, name, None)
        if expression is not None and len(expression.morph_target_binds) == 0:
            for key in keys:
                bind(expression, face, key)
    for name, keys in cfg.get("customExpressions", {}).items():
        bpy.ops.vrm.add_vrm1_expressions_custom_expression(armature_object_name=arm.name, custom_expression_name=name)
        expression = next(e for e in expressions.custom if e.custom_name == name)
        for key in keys:
            bind(expression, face, key)
    filled = {n: [b.index for b in e.morph_target_binds]
              for n, e in expressions.all_name_to_expression_dict().items() if len(e.morph_target_binds)}
    report["expressions"] = [{"name": n, "keys": keys} for n, keys in filled.items()]
    log("expressions", list(filled))


def expression_keys(arm):
    """{mesh: the shape keys some expression moves}."""
    used = {}
    for expression in arm.data.vrm_addon_extension.vrm1.expressions.all_name_to_expression_dict().values():
        for b in expression.morph_target_binds:
            used.setdefault(b.node.mesh_object_name, set()).add(b.index)
    return used


def loose_pieces(count, edges):
    """The number of the loose piece each vertex is in: the vertices joined by edges."""
    piece = list(range(count))

    def root(i):
        while piece[i] != i:
            piece[i] = piece[piece[i]]
            i = piece[i]
        return i

    for a, b in edges.tolist():
        piece[root(a)] = root(b)
    return np.array([root(i) for i in range(count)], dtype=np.int64)


def shrinks_away(obj):
    """
    The shape keys that shrink what they move to almost nothing, which is how an avatar hides a part of a mesh: {name: how much of the
    mesh it is, 0 to 1}. Told by the edges between the moved vertices, so a part of several pieces (two ear rings), each shrunk to a point
    of its own, counts as well. The part is whole loose pieces of the mesh: a key that pulls in a patch of a larger one (the skin under a
    suit) fits the mesh to something.
    """
    mesh = obj.data
    basis = np.empty(len(mesh.vertices) * 3, dtype=np.float32)
    edges = np.empty(len(mesh.edges) * 2, dtype=np.int32)
    mesh.shape_keys.key_blocks[0].data.foreach_get("co", basis)
    mesh.edges.foreach_get("vertices", edges)
    basis, edges = basis.reshape(-1, 3), edges.reshape(-1, 2)
    lengths = np.linalg.norm(basis[edges[:, 0]] - basis[edges[:, 1]], axis=1)
    whole = float(lengths.sum())
    pieces = None
    found = {}
    for kb in mesh.shape_keys.key_blocks[1:]:
        points = np.empty(basis.size, dtype=np.float32)
        kb.data.foreach_get("co", points)
        points = points.reshape(-1, 3)
        moved = np.linalg.norm(points - basis, axis=1)
        most = float(moved.max(initial=0))
        # a key that moves nothing but by the rounding of the FBX
        if whole == 0 or most < 1e-6 * whole:
            continue
        # keys often move the whole mesh a hair: only what moves by a twentieth of the most is the part
        part = moved >= most * 0.05
        inside = part[edges[:, 0]] & part[edges[:, 1]]
        before = float(lengths[inside].sum())
        ends = points[edges[inside]]
        after = float(np.linalg.norm(ends[:, 0] - ends[:, 1], axis=1).sum())
        if before == 0 or after >= before * SHRUNK:
            continue
        if pieces is None:
            pieces = loose_pieces(len(basis), edges)
        if part.sum() >= 0.9 * np.isin(pieces, pieces[part]).sum():
            found[kb.name] = before / whole
    return found


def find_hide_keys(arm):
    """
    Marks, in what the glTF keeps of a mesh's node, the shape keys that hide a part without saying so in their names ("Horns", "Choker"):
    ModelCapabilities sees only the names. A key of an expression is not one. A key that hides the whole mesh does what the mesh's own
    toggle does: it is not kept, and one that is on is the mesh switched off.
    """
    used = expression_keys(arm)
    for obj in bpy.data.objects:
        if obj.type != "MESH" or obj.data.shape_keys is None:
            continue
        hide = []
        for name, share in shrinks_away(obj).items():
            if TOGGLE_KEYS.search(name) or name in used.get(obj.name, ()):
                continue
            if share < 0.95:
                hide.append(name)
                continue
            kb = obj.data.shape_keys.key_blocks[name]
            if kb.value >= 0.5:
                obj["joi_hidden"] = True
                log("switched off by its shape key:", obj.name, name)
            kb.value = 0
        if hide:
            obj["joi_hide_keys"] = json.dumps(hide)
            log("shape keys that hide a part of", obj.name + ":", ", ".join(hide))


def prune_shape_keys(arm, cfg):
    """
    Keeps only the shape keys some expression uses, the toggles (TOGGLE_KEYS, find_hide_keys), and cfg["keepShapeKeys"] ({mesh: [names]}).
    three.js runs every
    morph target of a mesh in the vertex shader, and the Looking Glass draws each mesh once per view (66 times), so a
    face with 230 keys of which 40 are used costs most of the frame. What a removed key does at its weight stays (the author fits a body to
    its clothes so), and so does that of an expression's key, which the viewer sets to 0 between the expressions. A toggle keeps its weight.
    """
    used = expression_keys(arm)
    for mesh_name, names in cfg.get("keepShapeKeys", {}).items():
        used.setdefault(mesh_name, set()).update(names)
    for obj in bpy.data.objects:
        if obj.type != "MESH" or obj.data.shape_keys is None:
            continue
        keep = used.get(obj.name, set())
        hide = json.loads(obj.get("joi_hide_keys", "[]"))
        keys = list(obj.data.shape_keys.key_blocks)
        before = len(keys) - 1
        for kb in keys[1:]:
            toggle = TOGGLE_KEYS.search(kb.name) or kb.name in hide
            if kb.name in keep or not toggle:
                bake_weight(obj, kb)
            if kb.name not in keep and not toggle:
                obj.shape_key_remove(kb)
        if obj.data.shape_keys is not None and len(obj.data.shape_keys.key_blocks) == 1:
            # only the basis left: no morph targets at all for this mesh
            obj.shape_key_remove(obj.data.shape_keys.key_blocks[0])
        after = len(obj.data.shape_keys.key_blocks) - 1 if obj.data.shape_keys else 0
        log("shape keys", obj.name, before, "->", after)


def setup_meta(arm, cfg):
    meta = arm.data.vrm_addon_extension.vrm1.meta
    meta.vrm_name = cfg.get("name") or "avatar"
    if len(meta.authors) == 0:
        meta.authors.add()
    meta.authors[0].value = cfg.get("author") or "unknown"


def main():
    cfg = load_config()
    try:
        log("step import")
        arm = import_fbx(cfg["fbx"])
        arm.data.vrm_addon_extension.spec_version = "1.0"
        remove = set(cfg.get("removeMeshes", []))
        describe_meshes(remove)
        write_report(cfg)
        remove_meshes(remove)
        mark_hidden(cfg)
        set_shape_keys(cfg)
        apply_negative_scales()
        log("step shape keys")
        clean_shape_keys(cfg)
        log("step materials")
        setup_materials(cfg)
        downscale_images(cfg.get("maxTextureSize", 2048))
        write_report(cfg)
        log("step humanoid")
        setup_humanoid(arm, cfg)
        log("step expressions")
        setup_expressions(arm, cfg)
        find_hide_keys(arm)
        if cfg.get("pruneShapeKeys", True):
            prune_shape_keys(arm, cfg)
        setup_meta(arm, cfg)
        report["triangles"] = sum(triangles(o) for o in bpy.data.objects if o.type == "MESH")
        log("triangles", report["triangles"])
        write_report(cfg)
        log("step export")
        bpy.ops.object.select_all(action="DESELECT")
        result = bpy.ops.export_scene.vrm(filepath=cfg["output"], armature_object_name=arm.name, ignore_warning=True)
        if "FINISHED" not in result:
            raise RuntimeError("the VRM export failed: " + ("; ".join(export_errors(arm)) or str(result)))
        log("done", cfg["output"])
    except Exception as e:
        report["error"] = str(e)
        write_report(cfg)
        traceback.print_exc()
        log("FAILED", e)
        sys.exit(1)


main()
