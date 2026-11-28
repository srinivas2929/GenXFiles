package in.genxworld.files.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

/** One look for every GenX Files screen (dark, flat, IDE-like). */
public final class Theme {
	private Theme() {}

	public static final int BG = 0xFF1E1F22;
	public static final int PANEL = 0xFF2B2D30;
	public static final int PANEL_2 = 0xFF313338;
	public static final int ROW_HOVER = 0xFF2E3137;
	public static final int ROW_SELECTED = 0xFF2E436E;
	public static final int BORDER = 0xFF43454A;
	public static final int ACCENT = 0xFF3574F0;
	public static final int ACCENT_HOVER = 0xFF4A85F5;
	public static final int TEXT = 0xFFDFE1E5;
	public static final int MUTED = 0xFF8C8F94;
	public static final int FAINT = 0xFF5F6268;
	public static final int DANGER = 0xFFE5534B;
	public static final int OK = 0xFF5FB865;
	public static final int WARN = 0xFFE0A030;
	public static final int FOLDER = 0xFFD9A343;

	public static final Identifier MONO_ID = Identifier.fromNamespaceAndPath("genxfiles", "mono");
	public static final Style MONO = Style.EMPTY.withFont(new FontDescription.Resource(MONO_ID));

	public static Component mono(String s, int color) {
		return Component.literal(s).withStyle(MONO.withColor(color & 0xFFFFFF));
	}

	public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		g.fill(x, y, x + w, y + h, PANEL);
		g.outline(x, y, w, h, BORDER);
	}

	/** Text cut to a width with "…". */
	public static String fit(Font font, String s, int width) {
		if (font.width(s) <= width) return s;
		String cut = font.plainSubstrByWidth(s, Math.max(0, width - font.width("…")));
		return cut + "…";
	}

	public static String size(long bytes) {
		if (bytes < 1024) return bytes + " B";
		if (bytes < 1024 * 1024) return String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0);
		if (bytes < 1024L * 1024 * 1024) return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0);
		return String.format(java.util.Locale.ROOT, "%.2f GB", bytes / 1073741824.0);
	}

	public static String ago(long millis) {
		if (millis <= 0) return "";
		long s = Math.max(0, (System.currentTimeMillis() - millis) / 1000);
		if (s < 60) return "just now";
		if (s < 3600) return (s / 60) + " min ago";
		if (s < 86400) return (s / 3600) + " h ago";
		if (s < 86400L * 30) return (s / 86400) + " d ago";
		return new java.text.SimpleDateFormat("dd MMM yyyy").format(new java.util.Date(millis));
	}

	/** Small file-type badge: folder shape or a page with a coloured corner. */
	public static void fileIcon(GuiGraphicsExtractor g, int x, int y, boolean dir, String name) {
		if (dir) {
			g.fill(x, y + 2, x + 5, y + 3, FOLDER);
			g.fill(x, y + 3, x + 12, y + 11, FOLDER);
			g.fill(x + 1, y + 5, x + 11, y + 10, 0xFFE8B95A);
			return;
		}
		int c = typeColor(name);
		g.fill(x + 1, y, x + 9, y + 12, 0xFFB9BBC0);
		g.fill(x + 2, y + 1, x + 8, y + 11, 0xFFE6E7EA);
		g.fill(x + 6, y, x + 9, y + 3, c);
		g.fill(x + 3, y + 5, x + 7, y + 6, c);
		g.fill(x + 3, y + 7, x + 7, y + 8, c);
		g.fill(x + 3, y + 9, x + 6, y + 10, c);
	}

	public static int typeColor(String name) {
		String n = name.toLowerCase(java.util.Locale.ROOT);
		if (n.endsWith(".yml") || n.endsWith(".yaml")) return 0xFFCB6E9A;
		if (n.endsWith(".json") || n.endsWith(".mcmeta")) return 0xFFE0A030;
		if (n.endsWith(".properties") || n.endsWith(".conf") || n.endsWith(".cfg") || n.endsWith(".ini") || n.endsWith(".toml")) return 0xFF6AAB73;
		if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".gif")) return 0xFF2AACB8;
		if (n.endsWith(".jar") || n.endsWith(".zip")) return 0xFFCF8E6D;
		if (n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".log")) return 0xFF8C8F94;
		return 0xFF56A8F5;
	}
}
