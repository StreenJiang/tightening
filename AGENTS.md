# Repository Guidelines

## Project Structure & Module Organization

Application code lives under `src/main/java/com/tightening`. Keep REST endpoints in `controller/`, business rules in `service/`, persistence types in `entity/` and `mapper/`, and device integrations in `device/` and `netty/protocol/`. The task state machine is organized under `lifecycle/`; export implementations belong in `export/`.

Runtime configuration, translations, and Flyway migrations are in `src/main/resources`. Add schema changes as a new, immutable `db/migration/V<version>__<description>.sql` file. Tests mirror production packages under `src/test/java/com/tightening`; test-only fixtures belong in `src/test/resources`. Architecture and API notes live in `docs/` and `CONTEXT.md`.

## Build, Test, and Development Commands

- `./mvnw clean verify` compiles the project and runs the full test suite.
- `./mvnw test` runs JUnit tests without packaging.
- `./mvnw -Dtest=AtlasFrameCodecTest test` runs one test class during focused work.
- `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` starts the application with development settings.
- `./mvnw clean package -DskipTests` creates `target/tightening-0.0.1-SNAPSHOT.jar`; use only after tests have passed separately.

Use JDK 21. Prefer the checked-in Maven wrapper so local and CI commands remain consistent.

## Coding Style & Naming Conventions

Use four-space indentation and standard Java formatting. Packages are lowercase; classes, records, and enums use `PascalCase`; methods and fields use `camelCase`; constants use `UPPER_SNAKE_CASE`. Keep Spring components focused on their layer and favor constructor injection (typically Lombok `@RequiredArgsConstructor`). Name protocol-specific classes clearly, such as `AtlasFrameCodec` or `SudongX7Handler`. No formatter or linter is currently enforced, so match nearby code and keep imports organized.

## Testing Guidelines

Tests use JUnit 5, Spring Boot Test, and AssertJ. Name test classes `<Subject>Test` and test methods after observable behavior. Mirror the source package, cover success and failure paths, and use protocol sample fixtures for codec/parser changes. Run `./mvnw test` before submitting. The project has no stated coverage threshold; prioritize lifecycle transitions, device state, persistence, and wire-format edge cases.

## Commit & Pull Request Guidelines

Recent history follows Conventional Commit prefixes: `feat:`, `fix:`, `refactor:`, and `docs:`. Write an imperative, scoped summary, for example `fix: reject truncated Atlas frames`. Keep commits cohesive.

Pull requests should explain the behavior change, affected protocols or APIs, configuration/migration impact, and verification performed. Link relevant issues, update `README.md` or `docs/` when behavior changes, and include request/response examples for API changes. Add screenshots only for user-visible output.

## Configuration & Safety

Do not commit local SQLite databases, credentials, device addresses, or generated `target/` artifacts. Put environment-specific values in the appropriate Spring profile and document any new setting and its safe default.
