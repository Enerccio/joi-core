# CLAUDE.md

joi-core: the core of Joi, a library (a JAR) for applications with a character: her conversation, memories, body and voice, their Vaadin UI and the HTTP API of
the chat. Java 25, on the platform llm-vaadin-commons (Vaadin Flow, Spring XML without Spring Boot, Hibernate + SQLite). `README.md` says what an application brings.
Joi has it as the git submodule `joi-core/`; the design (`DESIGN.md` → Core and assistant) and the developer manual (`manual/developer/core.md`, `testing.md`,
`chat-turn.md`, `bodies.md`, ...) are in Joi's repository.

## Commands

```sh
export JAVA_HOME=~/Library/Java/JavaVirtualMachines/corretto-26.0.2.1/Contents/Home   # mvn on the PATH runs on a JDK 24 on this Mac
mvn test -Dtest=ChatTurnTest       # the classes you touched; the whole suite: mvn test
mvn install -DskipTests            # the JAR and the test-jar into ~/.m2, where an application built alone takes them
mvn test -Dtest=CoreToolsGoldenTest -Djoi.golden.write=true   # writes the golden file of her functions again (fails on purpose; read the diff)
```

It needs the platform (with its test-jar), `joi-parent` and `joi-protocol` in `~/.m2`: install them from Joi's repository (README.md → Building). As Joi's submodule the
same commands run from Joi's root with `-pl joi-core`. One Maven run at a time.

## Rules

- **A library shared by applications.** Fix a bug of the core here, not with a workaround in an application. Before editing: `git fetch` and `git status -sb`, pull when
  behind. After a push say which applications (Joi, and any other on the core) have their submodule pointer behind; move a pointer only when asked.
- **The core never refers to an application.** No class, bean or stored name of the assistant (nodes, tasks, alerts, workspace, events told to her, Joi's extensions).
  What an application adds comes in through an extension point: an interface of the core whose beans are collected by type, optional but for `DefaultsProvider`,
  with an explicit number where the place matters (`CoreToolOrder`, `CoreTab`). `CoreApplicationTest` runs the core with none of them.
- **The packages stay `com.github.enerccio.joi.*`.** Applications and extensions link to the names, and an application may have classes in the same packages.
  Renaming or moving a public class, a bean or a stored name breaks them.
- **No migrations here.** Prefer an `@ExtendedAttribute` (no schema change) for a field that no query, index or constraint needs. A real change of an entity needs a
  migration in every application, and `core-test-migration/V1__core.sql` written again from Joi: `mvn test -pl joi-server -Dtest=CoreSchemaTest
  -Djoi.core-schema.write=true` in Joi's repository. Never edit that file by hand. Extended attributes that an application uses on `Joi` or `JoiUserSetting` stay declared
  here: an undeclared one is lost at the next save.
- **Mind the prompt cache.** Function names, descriptions and schemas are the same in every turn: no time, count, list that changes, or anything per turn in them; offer
  the same functions every turn and let one fail with a message. What changes goes late: into the new user message or a tool's result. `CoreToolsGoldenTest` holds the
  functions and their order; Joi's `ToolsGoldenTest` holds them with the assistant's, so a change that is meant is written in both.
- **Every prompt is a template** the user can change: a `JoiPromptField` with its default in `JoiDefaults` and its variables in a `*TemplateData`, rendered with
  `PersonaService.render`. No prompt from strings in a service. Don't name a variable after a SillyTavern macro (the platform's `TemplateData` lists them).
- **Files go through the disk:** uploads, downloads, exports and imports are streams and temp files, never a whole file in memory; a file becomes a `Resource` with
  `ResourceService.saveFile`.
- **Style:** as Marginalia's: `*ServiceImpl` and `Jpa*Repository` with their beans in `joi-core-services.xml`, `@CommonTx` / `@CommonTxReadOnly`, ownership through
  `findForUser`, UI classes made with `new` and `@Configurable` (woven here), other threads through `ui.access(...)`, UI texts in `J_L` and its bundle, styles in
  `joi-styles.css` and `JoiCssStyles`, no inline styles.
- **Tests** boot the smallest application on the core (`core-application-config.xml`) with a fake model: no network, no key. A test that needs the assistant is Joi's.
  The test-jar has the fixtures Joi's tests share: install after changing one.
- **The version** is the core's own (a plain number, as the platform's); an application's release tag does not change it. The platform's versions in the POM follow the
  platform and are the same as the application's.
- **Docs are part of the feature:** the pages are in Joi's `manual/`; update them with the pointer of the submodule. A manual says how it works now, not what changed.
- **Never commit test avatars** or anything from an avatar package (`.vrm`, `.fbx`, `.joim`, textures, snapshots), API keys or other secrets.
- `git add` new files by path; commit or push only when the user asks.
