package in.genxworld.files.ui;

import in.genxworld.files.GenXFiles;
import in.genxworld.files.net.FilesClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Pick files to upload from .minecraft/genxfiles/uploads (or drop them on the window from anywhere).
 * With replaceTarget set, the chosen file replaces that one server file.
 */
public class UploadScreen extends BaseScreen {
	private static final int ROW_H = 18;
	private final FileManagerScreen manager;
	private final String folder;
	private final String replaceTarget;
	private final List<Path> files = new ArrayList<>();
	private final List<Boolean> checked = new ArrayList<>();
	private int scroll;
	private FlatButton uploadButton;

	public UploadScreen(FileManagerScreen manager, String folder, String replaceTarget) {
		super(manager, replaceTarget == null ? "Upload files" : "Replace " + Paths.name(replaceTarget));
		this.manager = manager;
		this.folder = folder;
		this.replaceTarget = replaceTarget;
	}

	@Override
	protected void init() {
		super.init();
		scan();
		int bx = width - 12;
		addRenderableWidget(new FlatButton(bx - 64, 5, 64, 18, "Refresh", FlatButton.Kind.NORMAL, this::scan).tip("Look in the uploads folder again"));
		addRenderableWidget(new FlatButton(bx - 64 - 6 - 104, 5, 104, 18, "Open uploads folder", FlatButton.Kind.NORMAL,
				() -> Transfers.openFolder("uploads")).tip("Put files here, then press Refresh"));
		uploadButton = addRenderableWidget(new FlatButton(width - 12 - 110, height - 30, 110, 20, replaceTarget == null ? "Upload" : "Replace", FlatButton.Kind.PRIMARY, this::go));
		addRenderableWidget(new FlatButton(width - 12 - 110 - 6 - 80, height - 30, 80, 20, "Cancel", FlatButton.Kind.NORMAL, this::onClose));
	}

	private void scan() {
		files.clear();
		checked.clear();
		Path dir = GenXFiles.localFolder("uploads");
		try (Stream<Path> s = Files.list(dir)) {
			s.filter(Files::isRegularFile).sorted().forEach(p -> { files.add(p); checked.add(false); });
		} catch (IOException ignored) {
		}
	}

	private List<Path> chosen() {
		List<Path> out = new ArrayList<>();
		for (int i = 0; i < files.size(); i++) if (checked.get(i)) out.add(files.get(i));
		return out;
	}

	private void go() {
		List<Path> c = chosen();
		if (c.isEmpty()) { setStatus(files.isEmpty() ? "Put files in the uploads folder first, or drop them on this window." : "Tick the files to upload.", Theme.WARN); return; }
		start(c);
	}

	private void start(List<Path> c) {
		if (replaceTarget != null) {
			minecraft.gui.setScreen(manager);
			Transfers.upload(manager, c.get(0), replaceTarget, () -> manager.load(manager.path()));
		} else {
			minecraft.gui.setScreen(manager);
			manager.uploadFiles(c);
		}
	}

	@Override
	public void onFilesDrop(List<Path> dropped) {
		if (FilesClient.get().state() != FilesClient.State.READY || dropped.isEmpty()) return;
		start(replaceTarget != null ? List.of(dropped.get(0)) : dropped);
	}

	private int top() { return 58; }
	private int bottom() { return height - 40; }

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		header(g, getTitle().getString(), replaceTarget == null ? "to " + FilesClient.get().rootLabel() + "/" + folder : "");
		g.text(font, "Drag files from your computer onto this window, or put them in .minecraft/genxfiles/uploads and tick them here.", 12, 38, Theme.MUTED, false);
		int x = 12, w = width - 24, top = top();
		g.fill(x, top, x + w, bottom(), 0xFF1A1B1E);
		g.outline(x, top, w, bottom() - top, Theme.BORDER);
		if (files.isEmpty()) g.centeredText(font, "The uploads folder is empty", x + w / 2, top + 30, Theme.MUTED);
		int rows = (bottom() - top - 2) / ROW_H;
		g.enableScissor(x + 1, top + 1, x + w - 1, bottom() - 1);
		for (int r = 0; r < rows && scroll + r < files.size(); r++) {
			int i = scroll + r;
			int ry = top + 1 + r * ROW_H;
			boolean hover = mouseX >= x && mouseX < x + w && mouseY >= ry && mouseY < ry + ROW_H;
			if (checked.get(i)) g.fill(x + 1, ry, x + w - 1, ry + ROW_H, Theme.ROW_SELECTED);
			else if (hover) g.fill(x + 1, ry, x + w - 1, ry + ROW_H, Theme.ROW_HOVER);
			g.outline(x + 8, ry + 4, 10, 10, checked.get(i) ? Theme.ACCENT : Theme.MUTED);
			if (checked.get(i)) g.fill(x + 10, ry + 6, x + 16, ry + 12, Theme.ACCENT);
			String name = files.get(i).getFileName().toString();
			Theme.fileIcon(g, x + 24, ry + 3, false, name);
			g.text(font, Theme.fit(font, name, w - 160), x + 42, ry + 5, Theme.TEXT, false);
			long size;
			try { size = Files.size(files.get(i)); } catch (IOException e) { size = 0; }
			g.text(font, Theme.size(size), x + w - 90, ry + 5, Theme.MUTED, false);
		}
		g.disableScissor();
		int n = chosen().size();
		g.text(font, n == 0 ? "" : n + " selected", 12, height - 24, Theme.TEXT, false);
		statusLine(g, height - 24, 90, width - 220);
		uploadButton.active = n > 0;
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int top = top();
		if (event.x() >= 12 && event.x() < width - 12 && event.y() >= top && event.y() < bottom()) {
			int i = scroll + (int) ((event.y() - top - 1) / ROW_H);
			if (i >= 0 && i < files.size()) {
				if (replaceTarget != null) for (int k = 0; k < checked.size(); k++) if (k != i) checked.set(k, false);
				checked.set(i, !checked.get(i));
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sx, double sy) {
		int rows = (bottom() - top() - 2) / ROW_H;
		scroll = (int) Math.max(0, Math.min(Math.max(0, files.size() - rows), scroll - Math.round(sy * 3)));
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.isConfirmation()) { go(); return true; }
		return super.keyPressed(e);
	}
}
