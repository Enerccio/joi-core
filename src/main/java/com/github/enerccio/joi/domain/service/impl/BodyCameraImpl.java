package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.bodies.BodyState;
import com.github.enerccio.joi.domain.bodies.ModelCapabilities;
import com.github.enerccio.joi.domain.bodies.ModelColors;
import com.github.enerccio.joi.domain.bodies.ToggleTree;
import com.github.enerccio.joi.domain.collections.ModelFormat;
import com.github.enerccio.joi.domain.model.impl.AnimationPack;
import com.github.enerccio.joi.domain.model.impl.Body;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.domain.service.AnimationPackService;
import com.github.enerccio.joi.domain.service.AnimationService;
import com.github.enerccio.joi.domain.service.BodyCamera;
import com.github.enerccio.joi.domain.service.BodyService;
import com.github.enerccio.joi.domain.service.ModelService;
import com.github.enerccio.joi.protocol.http.BodyColor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.input.BoundedInputStream;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Opens {@code renderer/photo.html} (built by {@code npm run build:photo} into the folder {@code joi.photo-page}, {@code JOI_PHOTO_PAGE}) in a
 * Chromium started for the photo and ended after it. The page, her model and the clips come from a small server on this machine's loopback
 * address with a secret in the path, which takes the picture too, so nothing of her is reachable for anybody else.
 * <p>
 * The browser is {@code joi.browser} ({@code JOI_BROWSER}), else Chrome.app on macOS, else a Chromium on the PATH; {@code joi.browser-args} are
 * arguments added for it (in a container {@code --no-sandbox}). One at a time: it takes some hundred megabytes.
 */
public class BodyCameraImpl implements BodyCamera {

    private static final Logger log = LoggerFactory.getLogger(BodyCameraImpl.class);

    static final String PAGE = "photo.html";
    private static final String MAC_CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
    private static final List<String> NAMES = List.of("chrome-headless-shell", "chromium", "chromium-browser", "google-chrome");
    private static final int WIDTH = 768;
    private static final int HEIGHT = 1024;
    private static final double EXPRESSION_WEIGHT = 0.8;
    /** Where in an animation she is caught: past its beginning, where she still leaves her rest pose. */
    private static final double MOMENT = 0.45;
    private static final long MAX_PHOTO_BYTES = 10 * 1024 * 1024;
    private static final long WAIT_SECONDS = 120;
    private static final long TIMEOUT_SECONDS = 90;

    /** Held while a browser runs. */
    private static final ReentrantLock RUNNING = new ReentrantLock(true);

    private record JsToggle(String mesh, String key, boolean hides, boolean shown, String parent) {
    }

    private record JsStep(int src, boolean loop, double speed, boolean inPlace, boolean reverse, List<Double> rotation, List<Double> translation, double blend) {
    }

    private record JsFace(String eyes, String expression) {
    }

    private record JsSequence(List<JsStep> steps, boolean loop, JsFace face) {
    }

    private record JsPhoto(int width, int height, String framing, int angle, int elevation) {
    }

    /** What {@code photo.js} reads. */
    private record Request(String model, List<JsToggle> toggles, List<BodyColor> colors, List<String> clips, JsSequence sequence, double moment, String expression, double weight, JsPhoto photo) {
    }

    @Autowired
    private BodyService bodyService;
    @Autowired
    private ModelService modelService;
    @Autowired
    private AnimationPackService animationPackService;
    @Autowired
    private AnimationService animationService;

    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    private String browser;
    private List<String> browserArgs = List.of();
    private String page;

    /** The browser to run; blank for the default. */
    public void setBrowser(String browser) {
        this.browser = StringUtils.trimToNull(browser);
    }

    /** More arguments for it, with spaces between them. */
    public void setBrowserArgs(String browserArgs) {
        this.browserArgs = StringUtils.isBlank(browserArgs) ? List.of() : List.of(browserArgs.strip().split("\\s+"));
    }

    /** The folder with the built page; blank for none: no photos. */
    public void setPage(String page) {
        this.page = StringUtils.trimToNull(page);
    }

    private String executable() {
        if (browser != null) {
            return new File(browser).canExecute() ? browser : null;
        }
        if (new File(MAC_CHROME).canExecute()) {
            return MAC_CHROME;
        }
        for (String folder : StringUtils.defaultString(System.getenv("PATH")).split(File.pathSeparator)) {
            for (String name : NAMES) {
                File file = new File(folder, name);
                if (file.isFile() && file.canExecute()) {
                    return file.getPath();
                }
            }
        }
        return null;
    }

    @Override
    public boolean ready() {
        return page != null && new File(page, PAGE).isFile() && executable() != null;
    }

    /** The body has only a reference to its model. */
    private Model model(Body body) throws Exception {
        Model model = body == null || body.getModel() == null ? null : modelService.find(body.getModel().getId());
        return model == null || model.isDeleted() || modelService.bodyFormat(model) != ModelFormat.VRM || modelService.bodyFile(model) == null ? null : model;
    }

    @Override
    public boolean shows(Body body) throws Exception {
        return model(body) != null;
    }

    @Override
    public File take(Shot shot) throws Exception {
        String executable = executable();
        if (!ready() || executable == null) {
            throw new IllegalStateException("The server has no camera");
        }
        Model model = model(shot.body());
        if (model == null) {
            throw new IllegalStateException("There is no model to photograph");
        }
        // every file by the name the page asks for
        Map<String, File> files = new LinkedHashMap<>();
        files.put("model.vrm", modelService.bodyFile(model));
        String request = gson.toJson(request(shot, model, files));
        if (!RUNNING.tryLock(WAIT_SECONDS, TimeUnit.SECONDS)) {
            throw new IllegalStateException("The camera is busy");
        }
        try {
            return draw(executable, request, files);
        } finally {
            RUNNING.unlock();
        }
    }

    private Request request(Shot shot, Model model, Map<String, File> files) throws Exception {
        List<String> clips = new ArrayList<>();
        JsSequence sequence = null;
        AnimationPack pose = shot.pose();
        if (pose != null) {
            List<JsStep> steps = new ArrayList<>();
            for (AnimationPackService.Step one : animationPackService.steps(pose)) {
                File clip = animationService.file(one.clip());
                if (clip == null) {
                    continue;
                }
                String name = "clip-" + one.clip().getId() + ".vrma";
                if (!clips.contains(name)) {
                    clips.add(name);
                    files.put(name, clip);
                }
                steps.add(new JsStep(clips.indexOf(name), false, one.step().speedOrDefault(), one.step().inPlace(), one.step().reverse(),
                        one.step().rotation(), one.step().translation(), one.step().blend()));
            }
            if (!steps.isEmpty()) {
                sequence = new JsSequence(steps, false, pose.getEyes() == null && pose.getExpression() == null ? null : new JsFace(pose.getEyes(), pose.getExpression()));
            }
        }
        return new Request("model.vrm", toggles(model, BodyState.toggles(model, bodyService.partStates(shot.body(), shot.profile()))),
                ModelColors.wire(bodyService.colors(shot.body(), shot.profile())), clips, sequence, MOMENT, shot.expression(), EXPRESSION_WEIGHT, new JsPhoto(WIDTH, HEIGHT, shot.framing().name().toLowerCase(Locale.ROOT), shot.angle(), shot.elevation()));
    }

    private static List<JsToggle> toggles(Model model, Map<String, Boolean> shown) {
        ModelCapabilities capabilities = ModelCapabilities.fromJson(model.getCapabilities());
        if (capabilities == null) {
            return List.of();
        }
        ToggleTree tree = ToggleTree.of(model, capabilities);
        return capabilities.toggles().stream().map(toggle -> new JsToggle(toggle.mesh(), toggle.key(), toggle.hides(),
                !model.getRemovedToggles().contains(toggle.id()) && shown.getOrDefault(toggle.id(), model.shownByDefault(toggle)), tree.parent(toggle.id()))).toList();
    }

    private File draw(String executable, String request, Map<String, File> files) throws Exception {
        Path work = Files.createTempDirectory("joi-photo");
        File photo = File.createTempFile("joi-photo", ".jpg");
        CompletableFuture<Void> taken = new CompletableFuture<>();
        ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        Process process = null;
        boolean good = false;
        long start = System.currentTimeMillis();
        try {
            String root = "/" + UUID.randomUUID() + "/";
            server.setExecutor(threads);
            server.createContext(root, exchange -> answer(exchange, root, request, files, photo, taken));
            server.start();
            List<String> command = new ArrayList<>(List.of(executable, "--headless", "--use-angle=swiftshader", "--enable-unsafe-swiftshader",
                    "--user-data-dir=" + work.resolve("profile"), "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--disable-sync",
                    "--disable-background-networking", "--disable-component-update", "--disable-dev-shm-usage", "--mute-audio",
                    // the page needs nothing but this server
                    "--host-resolver-rules=MAP * ~NOTFOUND , EXCLUDE 127.0.0.1", "--window-size=400,533", "--remote-debugging-port=0"));
            command.addAll(browserArgs);
            command.add("http://127.0.0.1:" + server.getAddress().getPort() + root + PAGE);
            File output = work.resolve("browser.log").toFile();
            process = new ProcessBuilder(command).directory(work.toFile()).redirectErrorStream(true).redirectOutput(output).start();
            process.onExit().thenAccept(ended -> taken.completeExceptionally(new IllegalStateException("The browser ended with " + ended.exitValue() + ": " + tail(output))));
            taken.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            log.info("A photo was taken in {} ms", System.currentTimeMillis() - start);
            good = true;
            return photo;
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IllegalStateException failed ? failed : new IllegalStateException(e.getCause().getMessage(), e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("The photo took longer than " + TIMEOUT_SECONDS + " seconds", e);
        } finally {
            if (process != null) {
                end(process);
            }
            server.stop(0);
            threads.shutdownNow();
            if (!good) {
                Files.deleteIfExists(photo.toPath());
            }
            FileUtils.deleteQuietly(work.toFile());
        }
    }

    /** The browser has processes of its own, which must not stay. */
    private static void end(Process process) throws InterruptedException {
        List<ProcessHandle> all = new ArrayList<>(process.descendants().toList());
        process.destroy();
        if (!process.waitFor(3, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor(3, TimeUnit.SECONDS);
        }
        all.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
    }

    private static String tail(File output) {
        try {
            return StringUtils.right(Files.readString(output.toPath(), StandardCharsets.ISO_8859_1).strip(), 400);
        } catch (IOException e) {
            return "";
        }
    }

    private void answer(HttpExchange exchange, String root, String request, Map<String, File> files, File photo, CompletableFuture<Void> taken) throws IOException {
        try (exchange) {
            String name = StringUtils.removeStart(exchange.getRequestURI().getPath(), root);
            if ("POST".equals(exchange.getRequestMethod())) {
                try (InputStream in = BoundedInputStream.builder().setInputStream(exchange.getRequestBody()).setMaxCount(MAX_PHOTO_BYTES).get()) {
                    if ("photo".equals(name)) {
                        Files.copy(in, photo.toPath(), StandardCopyOption.REPLACE_EXISTING);
                        exchange.sendResponseHeaders(204, -1);
                        taken.complete(null);
                    } else {
                        String message = StringUtils.abbreviate(new String(in.readNBytes(4000), StandardCharsets.UTF_8), 400);
                        exchange.sendResponseHeaders(204, -1);
                        taken.completeExceptionally(new IllegalStateException("The photo could not be drawn: " + message));
                    }
                }
                return;
            }
            if ("request.json".equals(name)) {
                byte[] json = request.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, json.length);
                exchange.getResponseBody().write(json);
                return;
            }
            File file = files.get(name);
            if (file == null) {
                // of the page: nothing outside its folder
                Path folder = Path.of(page).toRealPath();
                Path wanted = folder.resolve(name).normalize();
                file = wanted.startsWith(folder) ? wanted.toFile() : null;
            }
            if (file == null || !file.isFile()) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", name.endsWith(".html") ? "text/html" : name.endsWith(".js") ? "text/javascript" : "application/octet-stream");
            exchange.sendResponseHeaders(200, file.length());
            Files.copy(file.toPath(), exchange.getResponseBody());
        }
    }
}
