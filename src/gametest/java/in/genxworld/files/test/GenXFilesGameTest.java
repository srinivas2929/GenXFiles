package in.genxworld.files.test;

import com.mojang.blaze3d.platform.InputConstants;
import in.genxworld.files.net.FilesClient;
import in.genxworld.files.ui.ConfirmScreen;
import in.genxworld.files.ui.EditorScreen;
import in.genxworld.files.ui.FileInfoScreen;
import in.genxworld.files.ui.FileManagerScreen;
import in.genxworld.files.ui.PromptScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Drives the real screens with keyboard input against a fake server folder, checks the results on disk,
 * and takes screenshots of every screen.
 */
public class GenXFilesGameTest implements FabricClientGameTest {
	private File root;

	@Override
	public void runTest(ClientGameTestContext ctx) {
		try {
			setUpFiles();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		ctx.getInput().resizeWindow(1280, 720);
		ctx.waitTicks(2);
		LocalTransport transport = new LocalTransport(root);
		ctx.runOnClient(mc -> FilesClient.get().connect(transport));
		check(FilesClient.get().state() == FilesClient.State.READY, "hello handshake");

		// ── file manager
		ctx.setScreen(() -> new FileManagerScreen(null, ""));
		ctx.waitTicks(10);
		ctx.takeScreenshot("01-file-manager");

		// type to filter, Enter selects, Enter opens
		ctx.getInput().typeChars("conf");
		ctx.waitTicks(2);
		ctx.takeScreenshot("02-filter");
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.waitForScreen(EditorScreen.class);
		ctx.waitTicks(5);
		ctx.takeScreenshot("03-editor-yaml");

		// ── editing: go to end of line 2, Enter (auto indent), type a key
		ctx.runOnClient(mc -> area(mc).goToLine(2));
		ctx.getInput().pressKey(InputConstants.KEY_END);
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.getInput().typeChars("added-by-test: true");
		ctx.waitTicks(1);
		String text = ctx.computeOnClient(mc -> area(mc).getText());
		check(text.contains("\n  database:\n  added-by-test: true") || text.contains("added-by-test: true"), "typing into the editor:\n" + text);
		String line3 = ctx.computeOnClient(mc -> area(mc).getText().split("\n")[2]);
		check(line3.startsWith("  added-by-test"), "auto-indent keeps the indent, got '" + line3 + "'");

		// undo / redo
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_Z);
		ctx.getInput().releaseControl();
		String afterUndo = ctx.computeOnClient(mc -> area(mc).getText());
		check(!afterUndo.contains("added-by-test: true"), "Ctrl+Z undoes typing");
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_Y);
		ctx.getInput().releaseControl();
		check(ctx.computeOnClient(mc -> area(mc).getText()).contains("added-by-test: true"), "Ctrl+Y redoes");

		// auto-closing brackets/quotes
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.getInput().typeChars("list: [\"a");
		String l4 = ctx.computeOnClient(mc -> area(mc).getText().split("\n")[3]);
		check(l4.equals("  list: [\"a\"]"), "auto-close pairs, got '" + l4 + "'");
		ctx.getInput().typeChars("\"]");
		String l4b = ctx.computeOnClient(mc -> area(mc).getText().split("\n")[3]);
		check(l4b.equals("  list: [\"a\"]"), "typing over closers, got '" + l4b + "'");

		// toggle comment
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_SLASH);
		ctx.getInput().releaseControl();
		check(ctx.computeOnClient(mc -> area(mc).getText().split("\n")[3]).startsWith("  # list"), "Ctrl+/ comments the line");
		ctx.takeScreenshot("04-editor-edited");

		// save with Ctrl+S, then check the file on disk
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_S);
		ctx.getInput().releaseControl();
		ctx.waitTicks(5);
		String disk = read("config.yml");
		check(disk.contains("  added-by-test: true\n  # list: [\"a\"]"), "Ctrl+S saved to disk:\n" + disk);
		check(disk.endsWith("\n"), "trailing newline kept");
		check(!ctx.computeOnClient(mc -> area(mc).isModified()), "not modified after save");
		ctx.takeScreenshot("05-saved");

		// find
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_F);
		ctx.getInput().releaseControl();
		ctx.getInput().typeChars("prefix");
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.waitTicks(2);
		ctx.takeScreenshot("06-find");
		check(ctx.computeOnClient(mc -> area(mc).selectedText()).equalsIgnoreCase("prefix"), "Enter in find selects the match");
		ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);

		// Esc clears the selection, the next Esc closes the editor → back to the manager
		ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
		check(!ctx.computeOnClient(mc -> area(mc).hasSelection()), "Esc clears the selection");
		ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
		ctx.waitForScreen(FileManagerScreen.class);

		// ── JSON with a syntax error → the server refuses, the editor jumps to the line
		ctx.setScreen(() -> new FileManagerScreen(null, ""));
		ctx.waitTicks(3);
		ctx.getInput().typeChars("data.json");
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.waitForScreen(EditorScreen.class);
		ctx.waitTicks(3);
		ctx.takeScreenshot("07-editor-json");
		ctx.runOnClient(mc -> area(mc).goToLine(3));
		ctx.getInput().pressKey(InputConstants.KEY_END);
		ctx.getInput().typeChars(" oops");
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_S);
		ctx.getInput().releaseControl();
		ctx.waitForScreen(ConfirmScreen.class);
		ctx.waitTicks(2);
		ctx.takeScreenshot("08-save-error");
		ctx.getInput().pressKey(InputConstants.KEY_ESCAPE); // "Fix it"
		ctx.waitForScreen(EditorScreen.class);
		ctx.waitTicks(2);
		ctx.takeScreenshot("09-error-line");
		check(!read("data.json").contains("oops"), "broken JSON was not written");

		// ── other languages
		for (String name : new String[]{"server.properties", "Essentials/messages.yml", "scripts/start.sh", "web/index.html", "Essentials/src/Main.java"}) {
			ctx.runOnClient(mc -> {
				try {
					byte[] b = Files.readAllBytes(new File(root, name).toPath());
					mc.gui.setScreen(new EditorScreen(new FileManagerScreen(null, ""), name, b, new File(root, name).lastModified()));
				} catch (IOException e) {
					throw new RuntimeException(e);
				}
			});
			ctx.waitTicks(3);
			ctx.takeScreenshot("10-lang-" + name.replace('/', '_'));
		}

		// ── image preview
		ctx.runOnClient(mc -> {
			try {
				byte[] b = Files.readAllBytes(new File(root, "logo.png").toPath());
				mc.gui.setScreen(new FileInfoScreen(new FileManagerScreen(null, ""), "logo.png", b, 0));
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		});
		ctx.waitTicks(3);
		ctx.takeScreenshot("11-image");

		// ── new file prompt + folder navigation
		ctx.setScreen(() -> new FileManagerScreen(null, "Essentials"));
		ctx.waitTicks(3);
		ctx.takeScreenshot("12-folder");
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_N);
		ctx.getInput().releaseControl();
		ctx.waitForScreen(PromptScreen.class);
		ctx.getInput().typeChars("kits");
		ctx.takeScreenshot("13-new-file");
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.waitForScreen(EditorScreen.class);
		check(new File(root, "Essentials/kits.yml").isFile(), "new file created");
		ctx.getInput().typeChars("starter:");
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.getInput().typeChars("items: []");
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_S);
		ctx.getInput().releaseControl();
		ctx.waitTicks(3);
		check(read("Essentials/kits.yml").equals("starter:\n  items: []"), "new file saved, got:\n" + read("Essentials/kits.yml"));
		ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
		ctx.waitForScreen(FileManagerScreen.class);
		ctx.waitTicks(3);

		// delete confirm
		ctx.getInput().typeChars("kits");
		ctx.getInput().pressKey(InputConstants.KEY_RETURN);
		ctx.getInput().pressKey(InputConstants.KEY_DELETE);
		ctx.waitForScreen(ConfirmScreen.class);
		ctx.takeScreenshot("14-delete");
		ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
		ctx.waitForScreen(FileManagerScreen.class);
		check(new File(root, "Essentials/kits.yml").isFile(), "Esc cancels delete");

		// ── server reload in progress: banner, saving paused, folder refreshed afterwards
		ctx.runOnClient(mc -> {
			try {
				byte[] b = Files.readAllBytes(new File(root, "config.yml").toPath());
				mc.gui.setScreen(new EditorScreen(new FileManagerScreen(null, ""), "config.yml", b, new File(root, "config.yml").lastModified()));
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		});
		ctx.waitTicks(3);
		ctx.runOnClient(mc -> transport.pushState(true, "all plugins", 12, 34, "Enabling LuckPerms"));
		check(ctx.computeOnClient(mc -> FilesClient.get().reloadState().active()), "reload state received");
		ctx.getInput().typeChars("x");
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_S);
		ctx.getInput().releaseControl();
		ctx.waitTicks(3);
		ctx.takeScreenshot("15-reload-banner");
		check(!read("config.yml").startsWith("x"), "saving is paused during a reload");
		int before = ctx.computeOnClient(mc -> FilesClient.get().reloadsFinished());
		ctx.runOnClient(mc -> transport.pushState(false, "all plugins", 34, 34, "Done"));
		check(ctx.computeOnClient(mc -> FilesClient.get().reloadsFinished()) == before + 1, "reload finish noticed");
		ctx.getInput().holdControl();
		ctx.getInput().pressKey(InputConstants.KEY_S);
		ctx.getInput().releaseControl();
		ctx.waitTicks(3);
		check(read("config.yml").startsWith("x"), "saving works again after the reload");

		// not-connected screen
		ctx.runOnClient(mc -> FilesClient.get().reset());
		ctx.setScreen(() -> new FileManagerScreen(null, ""));
		ctx.waitTicks(2);
		ctx.takeScreenshot("16-not-connected");
		ctx.setScreen(() -> null);
	}

	private static in.genxworld.files.editor.CodeArea area(Minecraft mc) {
		if (!(mc.gui.screen() instanceof EditorScreen e)) throw new AssertionError("Editor is not open: " + mc.gui.screen());
		return e.area();
	}

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError("FAILED: " + what);
	}

	private String read(String rel) {
		try {
			return Files.readString(new File(root, rel).toPath(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private void write(String rel, String content) throws IOException {
		File f = new File(root, rel);
		f.getParentFile().mkdirs();
		Files.writeString(f.toPath(), content, StandardCharsets.UTF_8);
	}

	private void setUpFiles() throws IOException {
		root = new File("genxfiles-test-server/plugins").getAbsoluteFile();
		if (root.exists()) {
			try (var s = Files.walk(root.toPath())) {
				s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
			}
		}
		root.mkdirs();
		write("config.yml", """
				# GenX Test plugin
				storage:
				  database:
				    host: localhost
				    port: 3306
				    password: "change-me"   # keep this secret
				  pool-size: 10
				chat:
				  prefix: '<gradient:#3574f0:#5fb865>GEN X</gradient> &7» '
				  enabled: true
				  ratio: 0.75
				  banned-words:
				    - badword
				    - "another one"
				  empty: ~
				motd: |
				  Welcome to GEN X WORLD
				  Have fun %player_name%!
				""");
		write("data.json", """
				{
				  "version": 3,
				  "enabled": true,
				  "owners": ["Hemanth", "Speedy"],
				  "limits": { "homes": 5, "ratio": 1.5e2 },
				  "note": null
				}
				""");
		write("server.properties", """
				#Minecraft server properties
				motd=\\u00a7bGEN X WORLD
				max-players=100
				online-mode=false
				view-distance=10
				[section]
				key: value
				""");
		write("Essentials/messages.yml", """
				messages:
				  join: "<green>+ <white>{player} joined"
				  quit: "&c- &f%player% left"
				  list:
				    header: >-
				      Online players
				""");
		write("Essentials/src/Main.java", """
				package demo;

				/* A block
				   comment */
				@SuppressWarnings("unused")
				public final class Main {
					private static final int LIMIT = 42; // max
					public static void main(String[] args) {
						if (args.length > 0) System.out.println("Hello " + args[0]);
					}
				}
				""");
		write("scripts/start.sh", """
				#!/bin/bash
				# start the server
				export MEM="4G"
				if [ -f server.jar ]; then
				  java -Xmx$MEM -jar server.jar nogui
				fi
				""");
		write("web/index.html", """
				<!DOCTYPE html>
				<html lang="en">
				  <!-- a comment -->
				  <body class="dark">
				    <h1>GEN X &amp; WORLD</h1>
				  </body>
				</html>
				""");
		new File(root, "LuckPerms").mkdirs();
		write("LuckPerms/config.yml", "server: global\n");
		BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
			boolean ring = Math.abs(Math.hypot(x - 32, y - 32) - 22) < 6;
			img.setRGB(x, y, ring ? (0xFF << 24) | ((x * 4) << 16) | (120 << 8) | (y * 4) : 0x00000000);
		}
		ImageIO.write(img, "png", new File(root, "logo.png"));
		Files.write(new File(root, "GenXReload-1.9.0.jar").toPath(), new byte[]{0x50, 0x4B, 3, 4, 0, 0, 0, 0});
	}
}
