package in.genxworld.files.ui;

import com.mojang.blaze3d.Blaze3D;
import in.genxworld.files.GenXFiles;
import in.genxworld.files.net.FilesClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Download to .minecraft/genxfiles/downloads and upload from the computer. */
public final class Transfers {
	private Transfers() {}

	public static void download(BaseScreen screen, String remote, Runnable after) {
		String name = Paths.name(remote);
		screen.setStatus("Downloading " + name + "…", Theme.MUTED);
		screen.progress = 0;
		FilesClient.get().read(remote, p -> screen.progress = p, (bytes, modified) -> {
			screen.progress = -1;
			try {
				Path target = unique(GenXFiles.localFolder("downloads"), name);
				Files.write(target, bytes);
				screen.setStatus("Downloaded " + target.getFileName() + " to .minecraft/genxfiles/downloads", Theme.OK);
			} catch (IOException e) {
				screen.setStatus("Could not save the download: " + e.getMessage(), Theme.DANGER);
			}
			if (after != null) after.run();
		}, f -> {
			screen.progress = -1;
			screen.setStatus(f.message(), Theme.DANGER);
		});
	}

	public static void upload(BaseScreen screen, Path local, String remote, Runnable after) {
		byte[] data;
		try {
			if (!Files.isRegularFile(local)) { screen.setStatus(local.getFileName() + " is a folder — drop files, not folders.", Theme.WARN); return; }
			long size = Files.size(local);
			if (size > FilesClient.get().maxFile()) {
				screen.setStatus(local.getFileName() + " is " + Theme.size(size) + " — the server allows up to " + Theme.size(FilesClient.get().maxFile()), Theme.DANGER);
				return;
			}
			data = Files.readAllBytes(local);
		} catch (IOException e) {
			screen.setStatus("Can't read " + local.getFileName() + ": " + e.getMessage(), Theme.DANGER);
			return;
		}
		String name = Paths.name(remote);
		screen.setStatus("Uploading " + name + " (" + Theme.size(data.length) + ")…", Theme.MUTED);
		screen.progress = 0;
		FilesClient.get().write(remote, data, -1, false, p -> screen.progress = p, modified -> {
			screen.progress = -1;
			screen.setStatus("Uploaded " + name, Theme.OK);
			if (after != null) after.run();
		}, f -> {
			screen.progress = -1;
			screen.setStatus("Upload failed: " + f.message(), Theme.DANGER);
		});
	}

	public static void openFolder(String sub) {
		Blaze3D.openPath(GenXFiles.localFolder(sub));
	}

	private static Path unique(Path dir, String name) {
		Path p = dir.resolve(name);
		if (!Files.exists(p)) return p;
		int dot = name.lastIndexOf('.');
		String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
		for (int i = 1; ; i++) {
			p = dir.resolve(base + " (" + i + ")" + ext);
			if (!Files.exists(p)) return p;
		}
	}
}
