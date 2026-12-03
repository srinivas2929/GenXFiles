package in.genxworld.files.ui;

import com.mojang.blaze3d.platform.InputConstants;
import in.genxworld.files.GenXFiles;
import in.genxworld.files.editor.Language;
import in.genxworld.files.net.FilesClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Browse the server's files: open, edit, upload, download, rename, delete, reload. */
public class FileManagerScreen extends BaseScreen {
	private static final int ROW_H = 18;

	private String path;
	private List<FilesClient.Entry> entries;
	private final List<FilesClient.Entry> shown = new ArrayList<>();
	private String filter = "";
	private int selected = -1;
	private int scroll;
	private boolean loading;
	private String loadError;
	private EditBox search;
	private long lastClickTime;
	private int lastClickRow = -1;

	private final List<FlatButton> selectionButtons = new ArrayList<>();
	private final List<FlatButton> readyButtons = new ArrayList<>();
	private FlatButton openFolderButton;
	private int toolbarX;

	// breadcrumb hit boxes
	private final List<int[]> crumbBoxes = new ArrayList<>();
	private final List<String> crumbPaths = new ArrayList<>();

	public FileManagerScreen(Screen parent, String path) {
		super(parent, "GenX Files");
		this.path = path;
	}

	// ───────────────────────────── layout ─────────────────────────────

	private int listTop() { return 74; }
	private int listBottom() { return height - 50; }
	private int rowsVisible() { return Math.max(1, (listBottom() - listTop()) / ROW_H); }
	private int listX() { return 12; }
	private int listW() { return width - 24; }

	@Override
	protected void init() {
		super.init();
		selectionButtons.clear();
		readyButtons.clear();
		boolean ready = FilesClient.get().state() == FilesClient.State.READY;

		int bx = width - 12;
		bx = topButton(bx, 60, "Refresh", () -> load(path), "Reload this folder (F5)");
		bx = topButton(bx, 78, "New folder", this::newFolder, "Create a folder here");
		bx = topButton(bx, 70, "New file", this::newFile, "Create an empty file here (Ctrl+N)");
		bx = topButton(bx, 64, "Upload", this::upload, "Upload from your computer — or drag files onto this window");
		toolbarX = bx + 6;

		search = input(width - 12 - 170, 36, 170, "Filter this folder…", filter);
		search.setResponder(v -> { filter = v; applyFilter(); });
		search.visible = ready;

		int y = height - 44;
		int x = width - 12;
		x = selButton(x, 96, "Reload plugin", FlatButton.Kind.NORMAL, this::reloadSelected, "Reload the plugin this file belongs to");
		x = selButton(x, 60, "Delete", FlatButton.Kind.DANGER, this::deleteSelected, "Move to the server's trash (Delete)");
		x = selButton(x, 62, "Rename", FlatButton.Kind.NORMAL, this::renameSelected, "Rename (F2)");
		x = selButton(x, 72, "Download", FlatButton.Kind.NORMAL, this::downloadSelected, "Save a copy to .minecraft/genxfiles/downloads");
		selButton(x, 60, "Open", FlatButton.Kind.PRIMARY, this::openSelected, "Open (Enter or double-click)");

		openFolderButton = addRenderableWidget(new FlatButton(width - 12 - 110, height - 20, 110, 16, "Open downloads", FlatButton.Kind.GHOST,
				() -> Transfers.openFolder("downloads")));
		openFolderButton.visible = false;

		if (!ready) {
			int cy = (listTop() + listBottom()) / 2 + 22;
			addRenderableWidget(new FlatButton(width / 2 - 92, cy, 88, 20, "Try again", FlatButton.Kind.PRIMARY, this::retry));
			addRenderableWidget(new FlatButton(width / 2 + 4, cy, 88, 20, "Close", FlatButton.Kind.NORMAL, this::onClose));
		}
		for (FlatButton b : readyButtons) b.visible = ready;
		updateButtons();
		if (ready && entries == null && !loading) load(path);
		setFocused(null);
	}

	private int topButton(int right, int w, String label, Runnable r, String tip) {
		FlatButton b = addRenderableWidget(new FlatButton(right - w, 5, w, 18, label, FlatButton.Kind.NORMAL, r).tip(tip));
		readyButtons.add(b);
		return right - w - 6;
	}

	private int selButton(int right, int w, String label, FlatButton.Kind kind, Runnable r, String tip) {
		FlatButton b = addRenderableWidget(new FlatButton(right - w, height - 44, w, 20, label, kind, r).tip(tip));
		selectionButtons.add(b);
		return right - w - 6;
	}

	private void updateButtons() {
		boolean has = selectedEntry() != null && FilesClient.get().state() == FilesClient.State.READY;
		for (FlatButton b : selectionButtons) b.visible = has;
		if (openFolderButton != null) openFolderButton.visible = status.startsWith("Downloaded ");
	}

	// ───────────────────────────── data ─────────────────────────────

	private void retry() {
		minecraft.gui.setScreen(new FileManagerScreen(parent, path));
		if (FilesClient.get().state() != FilesClient.State.READY && minecraft.getConnection() != null) {
			GenXFiles.reconnect();
		}
	}

	public void load(String newPath) {
		loading = true;
		loadError = null;
		FilesClient.get().list(newPath, list -> {
			loading = false;
			boolean same = newPath.equals(path);
			String keep = same && selectedEntry() != null ? selectedEntry().name() : null;
			path = newPath;
			entries = list;
			if (!same) { scroll = 0; filter = ""; if (search != null) search.setValue(""); }
			applyFilter();
			selected = -1;
			if (keep != null) for (int i = 0; i < shown.size(); i++) if (shown.get(i).name().equals(keep)) selected = i;
			updateButtons();
		}, f -> {
			loading = false;
			if (entries == null || !newPath.equals(path)) {
				if (entries == null) { loadError = f.message(); }
				else setStatus(f.message(), Theme.DANGER);
			} else setStatus(f.message(), Theme.DANGER);
		});
	}

	private void applyFilter() {
		shown.clear();
		if (entries == null) return;
		String f = filter.toLowerCase(Locale.ROOT).trim();
		for (FilesClient.Entry e : entries) if (f.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(f)) shown.add(e);
		if (selected >= shown.size()) selected = -1;
		scroll = Math.max(0, Math.min(scroll, Math.max(0, shown.size() - rowsVisible())));
		updateButtons();
	}

	private FilesClient.Entry selectedEntry() {
		return selected >= 0 && selected < shown.size() ? shown.get(selected) : null;
	}

	private boolean exists(String name) {
		if (entries == null) return false;
		for (FilesClient.Entry e : entries) if (e.name().equalsIgnoreCase(name)) return true;
		return false;
	}

	// ───────────────────────────── actions ─────────────────────────────

	private void openSelected() {
		FilesClient.Entry e = selectedEntry();
		if (e != null) open(e);
	}

	private void open(FilesClient.Entry e) {
		String p = Paths.join(path, e.name());
		if (e.dir()) { load(p); return; }
		setStatus("Opening " + e.name() + "…", Theme.MUTED);
		progress = 0;
		FilesClient.get().read(p, pr -> progress = pr, (bytes, modified) -> {
			progress = -1;
			setStatus("", Theme.MUTED);
			if (Language.isImage(e.name())) minecraft.gui.setScreen(new FileInfoScreen(this, p, bytes, modified));
			else if (EditorScreen.looksLikeText(bytes) && (Language.isText(e.name()) || bytes.length < 4 * 1024 * 1024))
				minecraft.gui.setScreen(new EditorScreen(this, p, bytes, modified));
			else minecraft.gui.setScreen(new FileInfoScreen(this, p, bytes, modified));
		}, f -> { progress = -1; setStatus(f.message(), Theme.DANGER); });
	}

	private void newFile() {
		if (blockedByReload()) return;
		minecraft.gui.setScreen(new PromptScreen(this, "New file", "File name", "config.yml", "Create", n -> {
			String bad = PromptScreen.checkName(n);
			return bad != null ? bad : exists(n) ? "Something with that name is already here." : null;
		}, name -> {
			minecraft.gui.setScreen(this);
			String p = Paths.join(path, name);
			FilesClient.get().write(p, new byte[0], -1, false, null, modified -> {
				load(path);
				minecraft.gui.setScreen(new EditorScreen(this, p, new byte[0], modified));
			}, f -> setStatus(f.message(), Theme.DANGER));
		}));
	}

	private void newFolder() {
		if (blockedByReload()) return;
		minecraft.gui.setScreen(new PromptScreen(this, "New folder", "Folder name", "new-folder", "Create", n -> {
			String bad = PromptScreen.checkName(n);
			return bad != null ? bad : exists(n) ? "Something with that name is already here." : null;
		}, name -> {
			minecraft.gui.setScreen(this);
			FilesClient.get().mkdir(Paths.join(path, name), msg -> { setStatus(msg, Theme.OK); load(path); }, f -> setStatus(f.message(), Theme.DANGER));
		}));
	}

	private void renameSelected() {
		if (blockedByReload()) return;
		FilesClient.Entry e = selectedEntry();
		if (e == null) return;
		minecraft.gui.setScreen(new PromptScreen(this, "Rename " + (e.dir() ? "folder" : "file"), "New name", e.name(), "Rename", n -> {
			String bad = PromptScreen.checkName(n);
			return bad != null ? bad : (!n.equalsIgnoreCase(e.name()) && exists(n)) ? "Something with that name is already here." : null;
		}, name -> {
			minecraft.gui.setScreen(this);
			if (name.equals(e.name())) return;
			FilesClient.get().rename(Paths.join(path, e.name()), Paths.join(path, name), msg -> { setStatus(msg, Theme.OK); load(path); },
					f -> setStatus(f.message(), Theme.DANGER));
		}));
	}

	private void deleteSelected() {
		if (blockedByReload()) return;
		FilesClient.Entry e = selectedEntry();
		if (e == null) return;
		String what = e.dir() ? "the folder " + e.name() + " and everything in it" : e.name();
		minecraft.gui.setScreen(new ConfirmScreen(this, "Delete " + e.name() + "?",
				"This moves " + what + " to GenXReload's trash folder on the server, so it can still be recovered from there.",
				List.of(new ConfirmScreen.Option("Delete", FlatButton.Kind.DANGER, () -> {
							minecraft.gui.setScreen(this);
							FilesClient.get().delete(Paths.join(path, e.name()), msg -> { setStatus(msg, Theme.OK); load(path); },
									f -> setStatus(f.message(), Theme.DANGER));
						}),
						new ConfirmScreen.Option("Cancel", FlatButton.Kind.NORMAL, () -> minecraft.gui.setScreen(this)))));
	}

	private void downloadSelected() {
		FilesClient.Entry e = selectedEntry();
		if (e == null) return;
		if (e.dir()) { setStatus("Folders can't be downloaded — open it and download the files inside.", Theme.WARN); return; }
		Transfers.download(this, Paths.join(path, e.name()), this::updateButtons);
	}

	private void reloadSelected() {
		FilesClient.Entry e = selectedEntry();
		String p = e == null ? path : Paths.join(path, e.name());
		setStatus("Reloading…", Theme.MUTED);
		FilesClient.get().reload(p, m -> setStatus(m, m.startsWith("⚠") ? Theme.WARN : m.endsWith("…") ? Theme.MUTED : Theme.OK), m -> {},
				f -> setStatus(f.message(), Theme.DANGER));
	}

	private void upload() {
		if (blockedByReload()) return;
		minecraft.gui.setScreen(new UploadScreen(this, path, null));
	}

	/** Called by UploadScreen and drag &amp; drop. */
	public void uploadFiles(List<Path> files) {
		List<Path> todo = new ArrayList<>(files);
		uploadNext(todo);
	}

	private void uploadNext(List<Path> todo) {
		if (todo.isEmpty()) { load(path); return; }
		Path f = todo.remove(0);
		String name = f.getFileName().toString();
		Runnable go = () -> {
			minecraft.gui.setScreen(this);
			Transfers.upload(this, f, Paths.join(path, name), () -> uploadNext(todo));
		};
		if (exists(name)) {
			minecraft.gui.setScreen(new ConfirmScreen(this, "Replace " + name + "?",
					name + " already exists in this folder. The old file is backed up on the server before it is replaced.",
					List.of(new ConfirmScreen.Option("Replace", FlatButton.Kind.DANGER, go),
							new ConfirmScreen.Option("Skip", FlatButton.Kind.NORMAL, () -> { minecraft.gui.setScreen(this); uploadNext(todo); }))));
		} else go.run();
	}

	@Override
	public void onFilesDrop(List<Path> files) {
		if (FilesClient.get().state() != FilesClient.State.READY) return;
		uploadFiles(files);
	}

	// ───────────────────────────── rendering ─────────────────────────────

	private int seenReloads = FilesClient.get().reloadsFinished();

	@Override
	public void tick() {
		if (FilesClient.get().reloadsFinished() != seenReloads) {
			seenReloads = FilesClient.get().reloadsFinished();
			if (FilesClient.get().state() == FilesClient.State.READY) { load(path); setStatus("Server reload finished — folder refreshed", Theme.OK); }
		}
		if (FilesClient.get().state() == FilesClient.State.READY && entries == null && !loading && loadError == null) {
			rebuildWidgets();
		}
		updateButtons();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		FilesClient fc = FilesClient.get();
		header(g, "GenX Files", fc.state() == FilesClient.State.READY ? fc.rootLabel() + "/ · GenXReload " + fc.pluginVersion() : "",
				fc.state() == FilesClient.State.READY ? toolbarX - 8 : width - 12);

		if (fc.state() != FilesClient.State.READY) {
			drawNotReady(g, fc);
			super.extractRenderState(g, mouseX, mouseY, a);
			return;
		}

		// breadcrumbs
		crumbBoxes.clear();
		crumbPaths.clear();
		int cx = 12, cy = 41;
		List<String> parts = new ArrayList<>();
		parts.add(fc.rootLabel());
		if (!path.isEmpty()) parts.addAll(List.of(path.split("/")));
		String acc = "";
		for (int i = 0; i < parts.size(); i++) {
			if (i > 0) acc = Paths.join(acc, parts.get(i));
			String label = parts.get(i);
			int w = font.width(label);
			boolean last = i == parts.size() - 1;
			boolean hover = !last && mouseX >= cx - 2 && mouseX < cx + w + 2 && mouseY >= cy - 3 && mouseY < cy + 11;
			if (hover) g.fill(cx - 3, cy - 3, cx + w + 3, cy + 11, Theme.PANEL_2);
			g.text(font, label, cx, cy, last ? Theme.TEXT : hover ? Theme.ACCENT_HOVER : Theme.MUTED, false);
			crumbBoxes.add(new int[]{cx - 3, cy - 3, cx + w + 3, cy + 11});
			crumbPaths.add(acc);
			cx += w + 4;
			if (!last) { g.text(font, "›", cx, cy, Theme.FAINT, false); cx += font.width("›") + 4; }
			if (cx > width - 200) break;
		}

		// list
		int lx = listX(), lw = listW(), top = listTop();
		g.fill(lx, top - 16, lx + lw, listBottom(), 0xFF1A1B1E);
		g.outline(lx, top - 16, lw, listBottom() - top + 16, Theme.BORDER);
		g.fill(lx + 1, top - 15, lx + lw - 1, top, Theme.PANEL);
		int cName = lx + 26, cOwner = lx + lw - 330, cSize = lx + lw - 200, cMod = lx + lw - 110;
		g.text(font, "Name", cName, top - 11, Theme.MUTED, false);
		if (lw > 420) g.text(font, "Plugin", cOwner, top - 11, Theme.MUTED, false);
		g.text(font, "Size", cSize, top - 11, Theme.MUTED, false);
		g.text(font, "Modified", cMod, top - 11, Theme.MUTED, false);

		g.enableScissor(lx + 1, top, lx + lw - 1, listBottom() - 1);
		if (entries == null) {
			String msg = loadError != null ? loadError : "Loading…";
			g.centeredText(font, msg, lx + lw / 2, top + 30, loadError != null ? Theme.DANGER : Theme.MUTED);
		} else if (shown.isEmpty()) {
			g.centeredText(font, filter.isEmpty() ? "This folder is empty — drop files here to upload" : "Nothing matches \"" + filter + "\"",
					lx + lw / 2, top + 30, Theme.MUTED);
		}
		int rows = rowsVisible();
		for (int r = 0; r < rows && scroll + r < shown.size(); r++) {
			int i = scroll + r;
			FilesClient.Entry e = shown.get(i);
			int ry = top + r * ROW_H;
			boolean hover = mouseX >= lx && mouseX < lx + lw && mouseY >= ry && mouseY < ry + ROW_H && mouseY < listBottom();
			if (i == selected) g.fill(lx + 1, ry, lx + lw - 1, ry + ROW_H, Theme.ROW_SELECTED);
			else if (hover) g.fill(lx + 1, ry, lx + lw - 1, ry + ROW_H, Theme.ROW_HOVER);
			Theme.fileIcon(g, lx + 8, ry + 3, e.dir(), e.name());
			int nameMax = (lw > 420 ? cOwner : cSize) - cName - 10;
			g.text(font, Theme.fit(font, e.name(), nameMax), cName, ry + 5, Theme.TEXT, false);
			if (lw > 420 && !e.owner().isEmpty()) g.text(font, Theme.fit(font, e.owner(), cSize - cOwner - 8), cOwner, ry + 5, Theme.ACCENT_HOVER, false);
			g.text(font, e.dir() ? "—" : Theme.size(e.size()), cSize, ry + 5, Theme.MUTED, false);
			g.text(font, Theme.fit(font, Theme.ago(e.modified()), lx + lw - cMod - 8), cMod, ry + 5, Theme.MUTED, false);
		}
		g.disableScissor();

		// scrollbar
		if (shown.size() > rows) {
			int trackH = listBottom() - top;
			int thumbH = Math.max(12, trackH * rows / shown.size());
			int thumbY = top + (trackH - thumbH) * scroll / Math.max(1, shown.size() - rows);
			g.fill(lx + lw - 5, thumbY, lx + lw - 2, thumbY + thumbH, 0xFF4A4D53);
		}

		// footer
		g.fill(0, height - 50, width, height, Theme.PANEL);
		g.fill(0, height - 50, width, height - 49, Theme.BORDER);
		FilesClient.Entry sel = selectedEntry();
		String info = sel != null ? (sel.dir() ? "Folder " + sel.name() : sel.name() + " · " + Theme.size(sel.size()))
				: entries == null ? "" : count(entries, true) + " folders, " + count(entries, false) + " files";
		int infoMax = width - 24;
		for (FlatButton b : selectionButtons) if (b.visible) infoMax = Math.min(infoMax, b.getX() - 20);
		if (infoMax > 30) g.text(font, Theme.fit(font, info, infoMax), 12, height - 38, Theme.TEXT, false);
		if (status.isEmpty() && (progress < 0 || progress >= 1))
			g.text(font, Theme.fit(font, "Drop files here to upload  ·  Enter open  ·  F2 rename  ·  Del delete  ·  Backspace up  ·  type to filter", width - 24),
					12, height - 16, Theme.FAINT, false);
		statusLine(g, height - 16, 12, openFolderButton.visible ? width - 130 : width - 12);
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	private static int count(List<FilesClient.Entry> list, boolean dirs) {
		int n = 0;
		for (FilesClient.Entry e : list) if (e.dir() == dirs) n++;
		return n;
	}

	private void drawNotReady(GuiGraphicsExtractor g, FilesClient fc) {
		int cx = width / 2, cy = (listTop() + listBottom()) / 2 - 20;
		String title, line;
		int color = Theme.TEXT;
		switch (fc.state()) {
			case WAITING -> { title = "Connecting to the server…"; line = "Waiting for GenXReload to answer."; }
			case DENIED -> { title = "File access is not available"; line = fc.reason(); color = Theme.DANGER; }
			default -> {
				title = "No file bridge on this server";
				line = minecraft.getConnection() == null ? "Join a server that runs GenXReload 1.9 or newer, then press F8."
						: "This server doesn't run GenXReload 1.9+ (or it isn't reachable through the proxy).";
			}
		}
		g.centeredText(font, title, cx, cy, color);
		g.centeredText(font, line, cx, cy + 14, Theme.MUTED);
	}

	// ───────────────────────────── input ─────────────────────────────

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		double mx = event.x(), my = event.y();
		if (getFocused() instanceof EditBox) setFocused(null);
		for (int i = 0; i < crumbBoxes.size() - 1; i++) {
			int[] b = crumbBoxes.get(i);
			if (mx >= b[0] && mx < b[2] && my >= b[1] && my < b[3]) { load(crumbPaths.get(i)); return true; }
		}
		if (mx >= listX() && mx < listX() + listW() && my >= listTop() && my < listBottom() && entries != null) {
			int row = scroll + (int) ((my - listTop()) / ROW_H);
			if (row >= shown.size()) { selected = -1; updateButtons(); return true; }
			long now = System.currentTimeMillis();
			boolean dbl = row == lastClickRow && now - lastClickTime < 350;
			lastClickRow = row;
			lastClickTime = now;
			selected = row;
			updateButtons();
			if (dbl && event.button() == InputConstants.MOUSE_BUTTON_LEFT) open(shown.get(row));
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sx, double sy) {
		if (shown.size() > rowsVisible()) {
			scroll = (int) Math.max(0, Math.min(shown.size() - rowsVisible(), scroll - Math.round(sy * 3)));
			return true;
		}
		return super.mouseScrolled(x, y, sx, sy);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		boolean typing = getFocused() instanceof EditBox;
		if (e.isEscape()) {
			if (typing) { setFocused(null); return true; }
			onClose();
			return true;
		}
		if (FilesClient.get().state() != FilesClient.State.READY) return super.keyPressed(e);
		if (in.genxworld.files.editor.CodeArea.ctrl(e) && (e.shortcutKey() == 'f' || e.key() == InputConstants.KEY_F)) { setFocused(search); return true; }
		if (in.genxworld.files.editor.CodeArea.ctrl(e) && (e.shortcutKey() == 'n' || e.key() == InputConstants.KEY_N)) { newFile(); return true; }
		if (e.key() == InputConstants.KEY_F5) { load(path); return true; }
		if (typing) {
			if (e.isConfirmation() || e.isDown()) { setFocused(null); if (selected < 0 && !shown.isEmpty()) selected = 0; updateButtons(); return true; }
			return super.keyPressed(e);
		}
		int n = shown.size();
		if (e.isDown() && n > 0) { selected = Math.min(n - 1, selected + 1); revealSel(); return true; }
		if (e.isUp() && n > 0) { selected = Math.max(0, selected - 1); revealSel(); return true; }
		if (e.key() == InputConstants.KEY_HOME && n > 0) { selected = 0; revealSel(); return true; }
		if (e.key() == InputConstants.KEY_END && n > 0) { selected = n - 1; revealSel(); return true; }
		if (e.isConfirmation() && selectedEntry() != null) { openSelected(); return true; }
		if (e.key() == InputConstants.KEY_BACKSPACE && !path.isEmpty()) { load(Paths.parent(path)); return true; }
		if (e.key() == InputConstants.KEY_DELETE && selectedEntry() != null) { deleteSelected(); return true; }
		if (e.key() == InputConstants.KEY_F2 && selectedEntry() != null) { renameSelected(); return true; }
		return super.keyPressed(e);
	}

	@Override
	public boolean charTyped(CharacterEvent e) {
		if (!(getFocused() instanceof EditBox) && FilesClient.get().state() == FilesClient.State.READY && e.codepoint() > 32 && search != null) {
			// start typing anywhere to filter
			setFocused(search);
			return search.charTyped(e);
		}
		return super.charTyped(e);
	}

	private void revealSel() {
		if (selected < scroll) scroll = selected;
		if (selected >= scroll + rowsVisible()) scroll = selected - rowsVisible() + 1;
		updateButtons();
	}

	public String path() {
		return path;
	}
}
