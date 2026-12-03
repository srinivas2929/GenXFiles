package in.genxworld.files.test;

import com.google.gson.JsonParser;
import in.genxworld.files.net.FilesClient;
import in.genxworld.files.net.Transport;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pretends to be GenXReload's FileBridge, backed by a local folder. Same wire format. */
public final class LocalTransport implements Transport {
	private final File root;
	private final Map<Integer, Object[]> uploads = new HashMap<>(); // req -> {path, size, expected, validate, buffer}
	public int requests;

	public LocalTransport(File root) {
		this.root = root;
	}

	private interface W { void w(DataOutputStream o) throws IOException; }

	private void reply(W w) {
		try {
			ByteArrayOutputStream b = new ByteArrayOutputStream();
			try (DataOutputStream o = new DataOutputStream(b)) { w.w(o); }
			FilesClient.get().handle(b.toByteArray());
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	/** What GenXReload pushes during a reload. */
	public void pushState(boolean active, String title, int step, int total, String label) {
		reply(o -> { o.writeByte(7); o.writeInt(0); o.writeBoolean(active); o.writeUTF(title); o.writeInt(step); o.writeInt(total); o.writeUTF(label); o.writeBoolean(true); });
	}

	private void ok(int req, String msg, long mod) { reply(o -> { o.writeByte(4); o.writeInt(req); o.writeUTF(msg); o.writeLong(mod); }); }
	private void err(int req, String msg, int line) { reply(o -> { o.writeByte(5); o.writeInt(req); o.writeUTF(msg); o.writeInt(line); }); }

	private File f(String rel) {
		return rel.isEmpty() ? root : new File(root, rel);
	}

	@Override
	public void send(byte[] data) {
		requests++;
		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
			byte op = in.readByte();
			int req = in.readInt();
			switch (op) {
				case 1 -> { in.readInt(); in.readUTF(); reply(o -> { o.writeByte(1); o.writeInt(req); o.writeInt(1); o.writeBoolean(true); o.writeUTF(""); o.writeUTF("plugins"); o.writeInt(24576); o.writeLong(64L << 20); o.writeUTF("1.9.0-test"); }); }
				case 2 -> {
					String p = in.readUTF();
					File dir = f(p);
					File[] list = dir.listFiles();
					if (list == null) { err(req, "Folder not found: " + p, -1); return; }
					Arrays.sort(list, Comparator.comparing((File x) -> !x.isDirectory()).thenComparing(x -> x.getName().toLowerCase()));
					reply(o -> {
						o.writeByte(2); o.writeInt(req); o.writeUTF(p); o.writeInt(list.length);
						for (File x : list) {
							o.writeUTF(x.getName()); o.writeBoolean(x.isDirectory()); o.writeLong(x.isDirectory() ? 0 : x.length()); o.writeLong(x.lastModified());
							o.writeUTF(x.isDirectory() && p.isEmpty() && Character.isUpperCase(x.getName().charAt(0)) ? x.getName() : "");
						}
					});
				}
				case 3 -> {
					File x = f(in.readUTF());
					if (!x.isFile()) { err(req, "File not found", -1); return; }
					byte[] b = Files.readAllBytes(x.toPath());
					long mod = x.lastModified();
					int chunk = 256 * 1024;
					int off = 0;
					do {
						int len = Math.min(chunk, b.length - off), o0 = off;
						reply(o -> { o.writeByte(3); o.writeInt(req); o.writeLong(b.length); o.writeLong(mod); o.writeLong(o0); o.writeInt(len); o.write(b, o0, len); });
						off += len;
					} while (off < b.length);
				}
				case 4 -> {
					String p = in.readUTF();
					long size = in.readLong(), expected = in.readLong();
					boolean validate = in.readBoolean();
					uploads.put(req, new Object[]{p, size, expected, validate, new ByteArrayOutputStream()});
					ok(req, "ready", -1);
				}
				case 5 -> ((ByteArrayOutputStream) uploads.get(req)[4]).write(in.readAllBytes());
				case 6 -> {
					Object[] u = uploads.remove(req);
					File x = f((String) u[0]);
					byte[] b = ((ByteArrayOutputStream) u[4]).toByteArray();
					if (b.length != (long) u[1]) { err(req, "Upload incomplete", -1); return; }
					long expected = (long) u[2];
					if (expected > 0 && x.exists() && x.lastModified() != expected) { err(req, "CONFLICT: the file was changed on the server after you opened it.", -1); return; }
					if ((boolean) u[3]) {
						String problem = validate(x.getName(), new String(b, java.nio.charset.StandardCharsets.UTF_8));
						if (problem != null) {
							Matcher m = Pattern.compile("line (\\d+)").matcher(problem);
							err(req, "Not saved — " + problem, m.find() ? Integer.parseInt(m.group(1)) : -1);
							return;
						}
					}
					x.getParentFile().mkdirs();
					Files.write(x.toPath(), b);
					x.setLastModified(System.currentTimeMillis() + 1000);
					ok(req, "Saved " + x.getName(), x.lastModified());
				}
				case 7 -> { File x = f(in.readUTF()); if (x.mkdirs()) ok(req, "Created " + x.getName(), x.lastModified()); else err(req, "Could not create", -1); }
				case 8 -> { File x = f(in.readUTF()); deleteTree(x); ok(req, "Moved " + x.getName() + " to the trash", -1); }
				case 9 -> { File a = f(in.readUTF()), b = f(in.readUTF()); if (a.renameTo(b)) ok(req, "Renamed to " + b.getName(), b.lastModified()); else err(req, "Could not rename", -1); }
				case 10 -> {
					in.readUTF();
					ok(req, "Reloading TestPlugin…", -1);
					reply(o -> { o.writeByte(6); o.writeInt(req); o.writeUTF("✔ TestPlugin reloaded in 0.4s"); });
				}
				default -> err(req, "Unknown request " + op, -1);
			}
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private static String validate(String name, String text) {
		if (name.endsWith(".json")) {
			try { JsonParser.parseString(text); } catch (Exception e) { return e.getMessage(); }
		}
		if (name.endsWith(".yml")) {
			String[] lines = text.split("\n", -1);
			for (int i = 0; i < lines.length; i++) if (lines[i].startsWith("\t")) return "found character '\\t' that cannot start any token. (Do not use \\t for indentation) in 'reader', line " + (i + 1) + ", column 1";
		}
		return null;
	}

	private static void deleteTree(File f) {
		File[] k = f.listFiles();
		if (k != null) for (File c : k) deleteTree(c);
		f.delete();
	}
}
