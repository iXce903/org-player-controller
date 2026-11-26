# Org Player Controller

A Fabric mod for Minecraft 1.21.8 that adds a graphical interface for managing Carpet Org Addition fake players.

## Features

- Search and filter saved and online fake players.
- View player details, edit notes and groups, and manage saved records.
- Run group login and logout, schedule actions, and control online fake players.
- Create fake players or drop their inventory in batches by name prefix and number range.

## Installation

Install Fabric Loader 0.16.14 or later, Fabric API for Minecraft 1.21.8, Carpet, and Carpet Org Addition 1.41.0–1.41.7. The development build uses Carpet Org Addition 1.41.6.

For multiplayer, install Org Player Controller on the server and on each client that uses the interface. For single-player, install it in the local instance.

Press `P` to open the player list. Aim at an online fake player and press `O` to open its details. Both keys can be changed in Minecraft's Controls settings.

On multiplayer servers, the interface uses the existing `/playerManager` and `/player` permissions. Periodic relogin requires the `fakePlayerSpawnMemoryLeakFix` rule.

## Build from source

Use JDK 21. From the project directory, run `.\gradlew.bat build` on Windows or `./gradlew build` on Linux or macOS. The installable JAR is in `build/libs`. Gradle downloads the mod dependencies during the build.

## Release builds

- Increment `mod_version` in `gradle.properties` before each release. Use `v<mod version>+<Minecraft version>`, with the target `minecraft_version` as the suffix.
- Verify the new installable JAR in `build/libs`, for example `org-player-controller-v0.2.0+1.21.8.jar`.
- Keep earlier release JARs. Avoid `clean` if you keep previous releases in `build/libs`, and check that the previous JAR is still present after building.

## License

MIT. See [LICENSE](LICENSE).
