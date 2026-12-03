package in.genxworld.files.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;

/** Shared frame for all GenX Files screens: flat dark background, header, status line, framed inputs. */
public abstract class BaseScreen extends Screen {
	protected final Screen parent;
	private final List<EditBox> inputs = new ArrayList<>();
	protected String status = "";
	protected int statusColor = Theme.MUTED;
	private long statusTime;
	protected double progress = -1;

	protected BaseScreen(Screen parent, String title) {
		super(Component.literal(title));
		this.parent = parent;
	}

	@Override
	protected void init() {
		inputs.clear();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		g.fill(0, 0, width, height, Theme.BG);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		for (EditBox box : inputs) {
			if (!box.visible) continue;
			int fx = box.getX() - 5, fy = box.getY() - 5;
			g.fill(fx, fy, fx + box.getWidth() + 10, fy + box.getHeight() + 9, 0xFF1A1B1E);
			g.outline(fx, fy, box.getWidth() + 10, box.getHeight() + 9, box.isFocused() ? Theme.ACCENT : Theme.BORDER);
		}
		super.extractRenderState(g, mouseX, mouseY, a);
		reloadBanner(g);
	}

	/** While the server reloads plugins: a strip under the header with live progress. */
	private void reloadBanner(GuiGraphicsExtractor g) {
		var rs = in.genxworld.files.net.FilesClient.get().reloadState();
		if (!rs.active()) return;
		int y = 29, h = 18;
		g.fill(0, y, width, y + h, 0xF0352A12);
		g.fill(0, y + h - 1, width, y + h, Theme.WARN);
		int barW = Math.min(140, width / 4);
		int bx = width - 12 - barW;
		g.fill(bx, y + 7, bx + barW, y + 11, 0xFF4A3A1A);
		g.fill(bx, y + 7, bx + (int) (barW * rs.progress()), y + 11, Theme.WARN);
		String count = rs.total() > 0 ? " (" + rs.step() + "/" + rs.total() + ")" : "";
		String text = "⟳ Server is reloading " + rs.title() + count + (rs.label().isEmpty() ? "" : " — " + rs.label())
				+ " · saving is paused";
		g.text(font, Theme.fit(font, text, bx - 24), 12, y + 5, 0xFFFFD58A, false);
	}

	/** True (and shows why) while the server is reloading. */
	protected boolean blockedByReload() {
		if (!in.genxworld.files.net.FilesClient.get().reloadState().active()) return false;
		setStatus("The server is reloading plugins — try again when it's done.", Theme.WARN);
		return true;
	}

	/** A text field without the vanilla frame; the frame is drawn by this screen. Height on screen is 18 px. */
	protected EditBox input(int x, int y, int w, String hint, String value) {
		EditBox box = new EditBox(font, x + 5, y + 5, w - 10, 9, Component.literal(hint));
		box.setBordered(false);
		box.setMaxLength(1024);
		box.setTextColor(Theme.TEXT);
		box.setHint(Component.literal(hint).withStyle(Style.EMPTY.withColor(Theme.FAINT & 0xFFFFFF)));
		box.setValue(value == null ? "" : value);
		inputs.add(box);
		addRenderableWidget(box);
		return box;
	}

	/** Header bar; text stays left of maxX (where the toolbar buttons start). */
	protected void header(GuiGraphicsExtractor g, String title, String sub, int maxX) {
		g.fill(0, 0, width, 28, Theme.PANEL);
		g.fill(0, 28, width, 29, Theme.BORDER);
		g.fill(10, 9, 13, 19, Theme.ACCENT);
		String t = Theme.fit(font, title, Math.max(20, maxX - 18 - 8));
		g.text(font, t, 18, 10, Theme.TEXT, false);
		int sx = 26 + font.width(t);
		if (sub != null && !sub.isEmpty() && maxX - sx > 30) g.text(font, Theme.fit(font, sub, maxX - sx - 8), sx, 10, Theme.MUTED, false);
	}

	protected void header(GuiGraphicsExtractor g, String title, String sub) {
		header(g, title, sub, width - 12);
	}

	public void setStatus(String msg, int color) {
		this.status = msg == null ? "" : msg;
		this.statusColor = color;
		this.statusTime = System.currentTimeMillis();
	}

	protected void statusLine(GuiGraphicsExtractor g, int y, int x0, int x1) {
		if (progress >= 0 && progress < 1) {
			int bw = 120;
			int bx = x1 - bw;
			g.fill(bx, y + 3, bx + bw, y + 7, 0xFF33363C);
			g.fill(bx, y + 3, bx + (int) (bw * progress), y + 7, Theme.ACCENT);
			x1 = bx - 8;
		}
		if (!status.isEmpty()) {
			int c = statusColor;
			if (c == Theme.OK && System.currentTimeMillis() - statusTime > 6000) c = Theme.MUTED;
			g.text(font, Theme.fit(font, status, x1 - x0), x0, y, c, false);
		}
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
