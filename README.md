# joi-core

The core of [Joi](https://github.com/Enerccio/Joi), a Java library for applications with a character a user talks to: a self-hosted assistant like Joi, or a
roleplay chat. It is built on [LLM Vaadin Commons](https://github.com/Enerccio/llm-vaadin-commons), the platform (Vaadin Flow, Spring XML, Hibernate, SQLite, Flyway).

- **The character** (`Joi`): her personality, moods and stance, profiles, the user's settings for her.
- **The conversation:** the messages, the chat turn (streaming, tool rounds, images), prompt templates, memories, summaries, privacy mode.
- **Her body:** 3D models converted to VRM with Blender, outfits, spring bones, animations, `.joim` and `.joia` files, the viewer.
- **Her voice:** servers of text to speech and voice actors.
- **The UI and the API:** the Vaadin pages of all of this with their scripts and styles, and the HTTP API of the chat and of the body's files.

It has no nodes, tasks, alerts, web search or events told to her: those are Joi's, plugged into the core's extension points.

## Using it

```xml
<dependency>
  <groupId>io.github.enerccio</groupId>
  <artifactId>joi-core</artifactId>
  <version>0.1.0</version>
</dependency>
```

It is not published to a Maven repository: add this repository as a git submodule of the application and list `joi-core/protocol` and then `joi-core` as modules of
the application's reactor, as Joi does. The version is the core's own and does not follow the application's.

`protocol/` is a second artifact, `joi-core-protocol` (the same version, plain Java and Gson), for clients that need none of the rest: the JSON Schemas of the HTTP API,
its description `openapi-core.yaml`, the `.joim` and `.joia` files with their documentation, and the Java records that follow them
(`protocol/src/main/resources/joi-protocol`). `joi-core` depends on it. An application that adds calls has a protocol module of its own that depends on this one and takes the core's calls
into its OpenAPI document by `$ref`, as [Joi's](https://github.com/Enerccio/Joi/tree/master/joi-protocol) does. The files of both are in `joi-protocol/` on the class path, so give yours other names.

An application on the core is a WAR that brings:

- **its shell:** a `WebApplicationInitializer`, a `VaadinServlet`, an `AppShellConfigurator` that names `joi-styles.css` and then its own sheet, and the routes;
- **its Spring files**, which import `META-INF/spring/joi-core-platform.xml` and `joi-core-services.xml` from the class path and add the database, the localization
  (with `JoiLocalizationBundleEN`), the configuration and the session beans. The smallest set is
  `src/test/resources/META-INF/spring/core-application-config.xml`;
- **its persistence unit and its migrations** (see [The database](#the-database));
- **a `DefaultsProvider`** with its built-in texts: a subclass of `JoiDefaults`, whose texts speak of a personal assistant;
- **its name:** `META-INF/build-info/build-info.properties`, read by the platform;
- **the build:** the AspectJ, Vaadin and WAR plugins, as in Joi's `joi-server/pom.xml`.

What it adds to the core are beans of the core's interfaces (`FeaturesProvider` (no privacy mode, one model for everything, sent messages kept as they were), `WorkspaceFunctions` (more functions for the files of her workspace), `DocumentLimit` (how much of a PDF she reads), `ConversationContext` (several conversations of
a character: with whom, with which memories, with a body or not, with which model, and time counted in days of a story), `TurnToolProvider`, `EventSink`, `CharacterStage`, `ConversationHold`, `PromptFieldContributor`, `PromptInheritance` (more places a prompt
template can come from, between the character and the user's settings), the
contributors of tabs and settings, `JoiApiRoute`, ...), found by their type. The whole list, and each part in detail, is on the page
[The core](https://github.com/Enerccio/Joi/blob/master/manual/developer/core.md) of Joi's developer manual.

## The phone apps

`ios/` is **JoiKit**, a Swift package for the iOS app of an application: the types of the core's protocol, pairing and requests, event streams, the readers of `.joim` and `.joia`, the view that shows a body, the speech
player and image input. `swift test` runs its tests on a Mac. `renderer/` is the page the body view shows; `npm install && npm run build` writes it to `renderer/dist`, which the application puts into its app.

## The database

The core has entities but no migrations: the tables are the application's, in its own Flyway history, and when an entity of the core changes, every application on
it adds a migration.

`src/test/resources/core-test-migration/V1__core.sql` is the database of the core's own tests: the tables of the platform and the core, in one file. It is written
from an application's database, not by hand. Joi's `CoreSchemaTest` compares it with the database Joi's migrations make and writes it again. A new application can
start its history from it.

## Building

JDK 25 or newer and Maven 3.9. The platform is not on Maven Central and has to be in the local Maven repository first (`llm-vaadin-commons` 1.1.0 with its
test-jar, and `llm-vaadin-commons-protocol`):

```sh
git clone https://github.com/Enerccio/llm-vaadin-commons.git
mvn install -DskipTests -f llm-vaadin-commons/protocol/pom.xml
mvn install -DskipTests -f llm-vaadin-commons/pom.xml
```

Then, in this repository, the protocol before the core:

```sh
mvn install -f protocol/pom.xml    # joi-core-protocol, with its tests
mvn install -DskipTests            # the JAR and the test-jar into ~/.m2
mvn test                           # the tests: SQLite, a fake model server, no network
mvn test -Dtest=ChatTurnTest
```

Nothing of an application is needed.

The conversion of models and animations needs Blender with the VRM add-on (`joi.blender`); the tests do not.

## License

See [LICENSE](LICENSE).
