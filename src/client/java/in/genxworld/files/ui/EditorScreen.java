package in.genxworld.files.ui;

import com.mojang.blaze3d.platform.InputConstants;
import in.genxworld.files.editor.CodeArea;
import in.genxworld.files.editor.Language;
import in.genxworld.files.net.FilesClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The text editor: CodeArea plus a toolbar, find/replace bar and a status bar. */
public class EditorScreen extends BaseScreen {
	private final String path;
	private long modified;
	private final CodeArea area = new CodeArea();
	private boolean bom;
	private boolean crlf;
	private String encodingLabel = "UTF-8";
	private boolean saving;
	private int toolbarX;
	private int countX;

	private boolean findOpen;
	private EditBox findBox, replaceBox;
	private boolean matchCase;
	private String findText = "", replaceText = "";
	private int matches;
	private FlatButton caseButton;
	private final List<FlatButton> findButtons = new java.util.ArrayList<>();

	public EditorScreen(Screen parent, String path, byte[] data, long modified) {
		super(parent, Paths.name(path));
		this.path = path;
		this.modified = modified;
		String text = decode(data);
		area.setText(text, Language.of(Paths.name(path)));
		area.onChange(this::refreshMatches);
	}

	private String decode(byte[] data) {
		int off = 0;
		if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) { bom = true; off = 3; }
		String text;
		try {
			text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(java.nio.ByteBuffer.wrap(data, off, data.length - off)).toString();
		} catch (CharacterCodingException e) {
			text = new String(data, off, data.length - off, StandardCharsets.ISO_8859_1);
			encodingLabel = "ISO-8859-1";
		}
		int crlfCount = 0, lf = 0;
		for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') { lf++; if (i > 0 && text.charAt(i - 1) == '\r') crlfCount++; }
		crlf = lf > 0 && crlfCount * 2 >= lf;
		return text.replace("\r\n", "\n").replace('\r', '\n');
	}

	private byte[] encode() {
		String text = area.getText();
		if (crlf) text = text.replace("\n", "\r\n");
		byte[] body = text.getBytes(encodingLabel.equals("UTF-8") ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1);
		if (!bom) return body;
		byte[] out = new byte[body.length + 3];
		out[0] = (byte) 0xEF; out[1] = (byte) 0xBB; out[2] = (byte) 0xBF;
		System.arraycopy(body, 0, out, 3, body.length);
		return out;
	}

	/** No NUL bytes in the first 8 KB and mostly printable = text. */
	public static boolean looksLikeText(byte[] data) {
		int n = Math.min(data.length, 8192), bad = 0;
		for (int i = 0; i < n; i++) {
			int b = data[i] & 0xFF;
			if (b == 0) return false;
			if (b < 9 || (b > 13 && b < 32 && b != 27)) bad++;
		}
		return n == 0 || bad * 100 / n < 3;
	}

	// ───────────────────────────── layout ─────────────────────────────

	private int areaTop() { return findOpen ? 58 : 32; }

	@Override
	protected void init() {
		super.init();
		findButtons.clear();
		int x = width - 12;
		x -= 56; addRenderableWidget(new FlatButton(x, 5, 56, 18, "Close", FlatButton.Kind.NORMAL, this::onClose).tip("Close (Esc)"));
		x -= 6 + 96; addRenderableWidget(new FlatButton(x, 5, 96, 18, "Save & reload", FlatButton.Kind.NORMAL, () -> save(true, true))
				.tip("Save, then reload the plugin that owns this file (Ctrl+Shift+S)"));
		x -= 6 + 56; addRenderableWidget(new FlatButton(x, 5, 56, 18, "Save", FlatButton.Kind.PRIMARY, () -> save(true, false)).tip("Save (Ctrl+S)"));
		if (width >= 560) {
			x -= 6 + 46; addRenderableWidget(new FlatButton(x, 5, 46, 18, "Find", FlatButton.Kind.NORMAL, () -> openFind(false)).tip("Find / replace (Ctrl+F, Ctrl+H)"));
			x -= 6 + 70; addRenderableWidget(new FlatButton(x, 5, 70, 18, "Go to line", FlatButton.Kind.NORMAL, this::goToLinePrompt).tip("Ctrl+G"));
		}
		toolbarX = x;

		int fy = 36;
		int fw = Math.max(80, Math.min(180, (width - 12 - 26 - 26 - 62 - 74 - 30 - 70 - 34 - 18) / 2));
		findBox = input(12, fy, fw, "Find", findText);
		findBox.setResponder(v -> { findText = v; refreshMatches(); });
		replaceBox = input(12 + fw + 6, fy, fw, "Replace with", replaceText);
		replaceBox.setResponder(v -> replaceText = v);
		int bx = 12 + fw * 2 + 14;
		findButtons.add(addRenderableWidget(new FlatButton(bx, fy, 22, 18, "↑", FlatButton.Kind.NORMAL, () -> find(false)).tip("Previous (Shift+Enter / Shift+F3)")));
		bx += 26;
		findButtons.add(addRenderableWidget(new FlatButton(bx, fy, 22, 18, "↓", FlatButton.Kind.NORMAL, () -> find(true)).tip("Next (Enter / F3)")));
		bx += 26;
		findButtons.add(addRenderableWidget(new FlatButton(bx, fy, 58, 18, "Replace", FlatButton.Kind.NORMAL, this::replaceOne)));
		bx += 62;
		findButtons.add(addRenderableWidget(new FlatButton(bx, fy, 70, 18, "Replace all", FlatButton.Kind.NORMAL, this::replaceAll)));
		bx += 74;
		countX = bx + 32;
		caseButton = addRenderableWidget(new FlatButton(bx, fy, 26, 18, "Aa", matchCase ? FlatButton.Kind.PRIMARY : FlatButton.Kind.NORMAL, () -> {
			matchCase = !matchCase;
			refreshMatches();
			rebuildWidgets();
		}).tip("Match case"));
		findButtons.add(caseButton);
		findButtons.add(addRenderableWidget(new FlatButton(width - 12 - 22, fy, 22, 18, "×", FlatButton.Kind.GHOST, this::closeFind).tip("Close (Esc)")));
		setFindVisible(findOpen);
		layoutArea();
		if (findOpen) setFocused(findBox); else setFocused(null);
	}

	private void layoutArea() {
		area.x = 0;
		area.y = areaTop();
		area.w = width;
		area.h = height - 16 - areaTop();
		area.reveal();
	}

	private void setFindVisible(boolean v) {
		findBox.visible = v;
		replaceBox.visible = v;
		for (FlatButton b : findButtons) b.visible = v;
	}

	// ───────────────────────────── find ─────────────────────────────

	private void openFind(boolean replace) {
		String sel = area.selectedText();
		if (!sel.isEmpty() && !sel.contains("\n")) { findText = sel; findBox.setValue(sel); }
		findOpen = true;
		setFindVisible(true);
		layoutArea();
		area.setFocused(false);
		setFocused(replace ? replaceBox : findBox);
		if (!replace) { findBox.moveCursorTo(0, false); findBox.moveCursorTo(findBox.getValue().length(), true); }
		refreshMatches();
	}

	private void closeFind() {
		findOpen = false;
		setFindVisible(false);
		area.setFind("", false);
		layoutArea();
		focusCode();
	}

	private void refreshMatches() {
		if (!findOpen) { area.setFind("", false); matches = 0; return; }
		area.setFind(findText, matchCase);
		matches = findText.isEmpty() ? 0 : area.countMatches();
	}

	private void find(boolean forward) {
		if (findText.isEmpty()) return;
		if (!area.findNext(forward)) setStatus("No matches for \"" + findText + "\"", Theme.WARN);
	}

	private void replaceOne() {
		if (findText.isEmpty()) return;
		if (!area.replaceCurrent(replaceText)) setStatus("No more matches", Theme.WARN);
		refreshMatches();
	}

	private void replaceAll() {
		int n = area.replaceAll(replaceText);
		setStatus(n == 0 ? "No matches" : "Replaced " + n + (n == 1 ? " match" : " matches"), n == 0 ? Theme.WARN : Theme.OK);
		refreshMatches();
	}

	private void goToLinePrompt() {
		minecraft.gui.setScreen(new PromptScreen(this, "Go to line", "Line number (1–" + area.lineCount() + ")", String.valueOf(area.caretLine() + 1), "Go",
				v -> {
					try { int n = Integer.parseInt(v.trim()); return n >= 1 && n <= area.lineCount() ? null : "Pick a line from 1 to " + area.lineCount(); }
					catch (NumberFormatException e) { return "Type a number."; }
				}, v -> {
			minecraft.gui.setScreen(this);
			area.goToLine(Integer.parseInt(v.trim()));
			focusCode();
		}));
	}

	private void focusCode() {
		setFocused(null);
		area.setFocused(true);
	}

	// ───────────────────────────── saving ─────────────────────────────

	private void save(boolean validate, boolean reloadAfter) {
		save(validate, reloadAfter, modified, null);
	}

	private void save(boolean validate, boolean reloadAfter, long expected, Runnable after) {
		if (saving) return;
		if (blockedByReload()) return;
		if (FilesClient.get().state() != FilesClient.State.READY) { setStatus("Not connected to the server — can't save.", Theme.DANGER); return; }
		saving = true;
		byte[] data = encode();
		setStatus("Saving…", Theme.MUTED);
		progress = data.length > 64 * 1024 ? 0 : -1;
		FilesClient.get().write(path, data, expected, validate, p -> { if (data.length > 64 * 1024) progress = p; }, newModified -> {
			saving = false;
			progress = -1;
			modified = newModified;
			area.markSaved();
			setStatus("Saved " + Paths.name(path), Theme.OK);
			if (reloadAfter) reloadPlugin();
			if (after != null) after.run();
		}, f -> {
			saving = false;
			progress = -1;
			if (f.conflict()) {
				minecraft.gui.setScreen(new ConfirmScreen(this, "File changed on the server",
						"Someone (or a plugin) changed " + Paths.name(path) + " after you opened it. Overwrite their version with yours?",
						List.of(new ConfirmScreen.Option("Overwrite", FlatButton.Kind.DANGER, () -> {
									minecraft.gui.setScreen(this);
									save(validate, reloadAfter, -1, after);
								}),
								new ConfirmScreen.Option("Cancel", FlatButton.Kind.NORMAL, () -> minecraft.gui.setScreen(this)))));
				return;
			}
			if (f.line() > 0) {
				area.setErrorLine(f.line());
				setStatus(f.message(), Theme.DANGER);
				minecraft.gui.setScreen(new ConfirmScreen(this, "Not saved — line " + f.line() + " has a problem",
						f.message().replace("Not saved — ", ""),
						List.of(new ConfirmScreen.Option("Save anyway", FlatButton.Kind.DANGER, () -> {
									minecraft.gui.setScreen(this);
									save(false, reloadAfter, expected, after);
								}),
								new ConfirmScreen.Option("Fix it", FlatButton.Kind.PRIMARY, () -> { minecraft.gui.setScreen(this); focusCode(); }))));
				return;
			}
			setStatus(f.message(), Theme.DANGER);
		});
	}

	private void reloadPlugin() {
		FilesClient.get().reload(path, m -> setStatus(m, m.startsWith("⚠") ? Theme.WARN : m.endsWith("…") ? Theme.MUTED : Theme.OK), m -> {},
				f -> setStatus(f.message(), Theme.WARN));
	}

	@Override
	public void onClose() {
		if (!area.isModified()) { minecraft.gui.setScreen(parent); afterClose(); return; }
		minecraft.gui.setScreen(new ConfirmScreen(this, "Save changes to " + Paths.name(path) + "?",
				"You have changes that are not saved on the server yet.",
				List.of(new ConfirmScreen.Option("Save", FlatButton.Kind.PRIMARY, () -> {
							minecraft.gui.setScreen(this);
							save(true, false, modified, () -> { minecraft.gui.setScreen(parent); afterClose(); });
						}),
						new ConfirmScreen.Option("Don't save", FlatButton.Kind.DANGER, () -> { minecraft.gui.setScreen(parent); afterClose(); }),
						new ConfirmScreen.Option("Cancel", FlatButton.Kind.NORMAL, () -> minecraft.gui.setScreen(this)))));
	}

	private void afterClose() {
		if (parent instanceof FileManagerScreen fm) fm.load(fm.path());
	}

	// ───────────────────────────── rendering ─────────────────────────────

	@Override
	public void tick() {
		if (area.isFocused() && !(getFocused() instanceof EditBox)) minecraft.textInputManager().startTextInput(this);
	}

	@Override
	public void removed() {
		minecraft.textInputManager().stopTextInput(this);
		super.removed();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		header(g, Paths.name(path) + (area.isModified() ? " ●" : ""), FilesClient.get().rootLabel() + "/" + path, toolbarX - 8);
		if (findOpen) {
			g.fill(0, 29, width, areaTop() - 1, Theme.PANEL);
			g.fill(0, areaTop() - 1, width, areaTop(), Theme.BORDER);
			String count = findText.isEmpty() ? "" : matches == 0 ? "No results" : matches + (matches == 1 ? " result" : " results");
			g.text(font, Theme.fit(font, count, width - 40 - countX), countX, 41, matches == 0 && !findText.isEmpty() ? Theme.DANGER : Theme.MUTED, false);
		}
		area.render(g, mouseX, mouseY);

		// status bar
		int sy = height - 16;
		g.fill(0, sy, width, height, Theme.PANEL);
		g.fill(0, sy, width, sy + 1, Theme.BORDER);
		String sel = area.hasSelection() ? "  (" + area.selectedText().length() + " selected)" : "";
		String left = "Ln " + (area.caretLine() + 1) + ", Col " + (area.caretCol() + 1) + sel;
		g.text(font, left, 8, sy + 5, Theme.TEXT, false);
		String right = Language.displayName(Paths.name(path)) + "   " + (crlf ? "CRLF" : "LF") + "   " + encodingLabel + (bom ? " BOM" : "") + "   " + area.indentLabel()
				+ "   " + area.lineCount() + " lines";
		int rw = font.width(right);
		g.text(font, right, width - 8 - rw, sy + 5, Theme.MUTED, false);
		statusLine(g, sy + 5, 16 + font.width(left) + 12, width - 8 - rw - 16);
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	// ───────────────────────────── input ─────────────────────────────

	private static boolean key(KeyEvent e, char letter) {
		int kc = e.shortcutKey();
		if (kc >= 'a' && kc <= 'z') return kc == letter;
		return e.key() == InputConstants.KEY_A + (letter - 'a');
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		boolean ctrl = CodeArea.ctrl(e);
		boolean inFind = getFocused() == findBox || getFocused() == replaceBox;

		if (ctrl && key(e, 's')) { save(true, CodeArea.shift(e)); return true; }
		if (ctrl && key(e, 'f')) { openFind(false); return true; }
		if (ctrl && key(e, 'h')) { openFind(true); return true; }
		if (ctrl && key(e, 'g')) { goToLinePrompt(); return true; }
		if (e.key() == InputConstants.KEY_F3) { if (!findOpen) openFind(false); else find(!CodeArea.shift(e)); return true; }

		if (e.isEscape()) {
			if (findOpen) { closeFind(); return true; }
			if (area.keyPressed(e)) return true;
			onClose();
			return true;
		}
		if (inFind) {
			if (e.isConfirmation()) {
				if (getFocused() == replaceBox) replaceOne(); else find(!CodeArea.shift(e));
				return true;
			}
			if (e.isCycleFocus()) { setFocused(getFocused() == findBox ? replaceBox : findBox); return true; }
			return super.keyPressed(e);
		}
		if (getFocused() instanceof EditBox) return super.keyPressed(e);
		if (getFocused() != null) setFocused(null);
		area.setFocused(true);
		if (area.keyPressed(e)) return true;
		return false;
	}

	@Override
	public boolean charTyped(CharacterEvent e) {
		if (getFocused() instanceof EditBox) return super.charTyped(e);
		area.setFocused(true);
		return area.charTyped(e.codepoint());
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			if (getFocused() instanceof EditBox) area.setFocused(false);
			else if (minecraft.gui.screen() == this) { setFocused(null); area.setFocused(true); }
			return true;
		}
		if (area.isOver(event.x(), event.y())) {
			setFocused(null);
			area.mouseClicked(event.x(), event.y(), event.button(), event.hasShiftDown());
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (area.mouseDragged(event.x(), event.y())) return true;
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		area.mouseReleased();
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sx, double sy) {
		if (area.mouseScrolled(x, y, sx, sy, minecraft.hasShiftDown())) return true;
		return super.mouseScrolled(x, y, sx, sy);
	}

	@Override
	public void resize(int width, int height) {
		super.resize(width, height);
		layoutArea();
	}

	/** For tests. */
	public CodeArea area() {
		return area;
	}
}
