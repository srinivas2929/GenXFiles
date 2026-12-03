# GenX Files

Client mod (Fabric, Minecraft 26.3) for editing a server's files from inside the game.
It talks to **GenXReload 1.9+** on the server over the `genxreload:files` plugin channel.

* **F8** (or `/genxfiles`) opens the file manager.
* The editor is a real code editor: monospace font, line numbers, syntax colours for YAML, JSON, properties/INI,
  TOML, XML/HTML, Java/JS/Kotlin and similar, shell/Python, SQL and Markdown, plus MiniMessage tags and `&` colour
  codes inside strings.
* Saves are checked on the server (YAML/JSON). If there's a mistake the editor jumps to the line.
* While GenXReload reloads plugins, a banner shows the live progress, saving is paused, and the folder refreshes
  when it's done (GenXReload 1.10+).

## Editor keys

| Keys | Action |
|---|---|
| Ctrl+S / Ctrl+Shift+S | Save / save and reload the plugin |
| Ctrl+Z, Ctrl+Y (Ctrl+Shift+Z) | Undo, redo |
| Ctrl+F, Ctrl+H, F3 / Shift+F3 | Find, replace, next / previous |
| Ctrl+G | Go to line |
| Ctrl+/ | Comment or uncomment lines |
| Ctrl+D | Duplicate line or selection |
| Ctrl+Shift+K | Delete line |
| Alt+Up / Alt+Down | Move lines |
| Tab / Shift+Tab | Indent / outdent (whole lines when several are selected) |
| Ctrl+Left/Right, Ctrl+Backspace/Delete | Move or delete by word |
| Double-click / triple-click | Select word / line |

## File manager keys

Type to filter · Enter open · F2 rename · Delete delete (to the server trash) · Backspace parent folder ·
Ctrl+N new file · F5 refresh. Drag files from your computer onto the window to upload them.
Downloads go to `.minecraft/genxfiles/downloads`.

## Building

`./gradlew build` → `build/libs/GenXFiles-<version>.jar`. `./gradlew runClientGametest` runs the UI tests
(they drive the real screens against a local folder and take screenshots in `run/screenshots`).

The editor font is JetBrains Mono (SIL Open Font License 1.1, included in the jar).
