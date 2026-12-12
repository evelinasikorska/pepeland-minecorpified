# Pepeland Minecorpified

Bring MineCorp-style chat to the PepeLand Minecraft server with a client-side Fabric mod.

[Download the JAR](https://github.com/evelinasikorska/pepeland-minecorpified/releases/latest)

## Install

Use Minecraft Java 26.3, Java 25, Fabric Loader 0.20.1 or later, and Fabric API for 26.3. Put the JAR in your client’s `mods` folder. Remove any older Pepeland Chat Customizer JAR before starting the game. Existing settings carry over.

Chat features activate on any `*.pepeland.net` subdomain, including `play.pepeland.net`, `alt2.pepeland.net`, and `rescue.pepeland.net`.

With Mod Menu 21.0.0 or later, open **Mod Menu → Pepeland Minecorpified → Settings**. On PepeLand, you can also use `/pplchat`.

## Features

- Restyle local chat, global chat, and direct messages. Choose world icons or text tags.
- Customize rank colors and per-player name gradients, including in the tab list.
- Type `!message` to send to global chat or `!!message` to send a literal leading exclamation mark to the current channel.
- Highlight and autocomplete player mentions. Filter join and leave notices separately from chat styling.
- Preserve supported Chat Heads portraits, Figura badges, and chat click and hover actions. Supports PPL Mini chat tabs.
- English and Russian settings. No server-side installation required.

## Build

With JDK 25, run `./gradlew build` on macOS or Linux or `.\gradlew.bat build` in PowerShell. The build runs the test suite and writes the mod JAR to `build/libs/`.

## License

[MIT](LICENSE)
