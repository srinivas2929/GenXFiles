package in.genxworld.files.net;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Client side of the GenXReload file protocol. All callbacks run on the client thread.
 */
public final class FilesClient {
	public static final int PROTOCOL = 1;
	public static final String MOD_VERSION = "1.1.0";

	private static final byte C_HELLO = 1, C_LIST = 2, C_READ = 3, C_WRITE_BEGIN = 4, C_WRITE_CHUNK = 5, C_WRITE_COMMIT = 6,
			C_MKDIR = 7, C_DELETE = 8, C_RENAME = 9, C_RELOAD = 10, C_STAT = 11, C_CANCEL = 12;
	private static final byte S_HELLO = 1, S_LIST = 2, S_DATA = 3, S_OK = 4, S_ERROR = 5, S_NOTICE = 6, S_STATE = 7;

	/** Live reload progress pushed by GenXReload 1.10+. */
	public record ReloadState(boolean active, String title, int step, int total, String label, boolean holdingWorld, long since) {
		public static final ReloadState IDLE = new ReloadState(false, "", 0, 0, "", false, 0);

		public double progress() {
			return total <= 0 ? 0 : Math.min(1.0, step / (double) total);
		}
	}

	private ReloadState reloadState = ReloadState.IDLE;
	private int reloadsFinished;

	public ReloadState reloadState() { return reloadState; }

	/** Goes up by one every time a server reload finishes (screens use it to refresh). */
	public int reloadsFinished() { return reloadsFinished; }

	public record Entry(String name, boolean dir, long size, long modified, String owner) {}

	public record Failure(String message, int line) {
		public boolean conflict() { return message.startsWith("CONFLICT"); }
	}

	/** What the server said when we connected. */
	public enum State { NONE, WAITING, READY, DENIED }

	private static final FilesClient INSTANCE = new FilesClient();

	public static FilesClient get() { return INSTANCE; }

	private Transport transport;
	private State state = State.NONE;
	private String reason = "";
	private String rootLabel = "plugins";
	private int maxChunk = 24 * 1024;
	private long maxFile = 64L * 1024 * 1024;
	private String pluginVersion = "?";
	private int nextId = 1;
	private final Map<Integer, Request> pending = new HashMap<>();
	private final Deque<byte[]> outgoing = new ArrayDeque<>();
	private Consumer<String> noticeListener = s -> {};

	private FilesClient() {}

	// ───────────────────────────── connection ─────────────────────────────

	public void connect(Transport t) {
		this.transport = t;
		this.state = State.WAITING;
		int id = nextId++;
		pending.put(id, new Request() {
			@Override void hello(boolean allowed, String why, String root, int chunk, long max, String version) {
				state = allowed ? State.READY : State.DENIED;
				reason = why;
				rootLabel = root;
				maxChunk = Math.max(1024, Math.min(30000, chunk));
				maxFile = max;
				pluginVersion = version;
			}
		});
		send(out -> { out.writeByte(C_HELLO); out.writeInt(id); out.writeInt(PROTOCOL); out.writeUTF(MOD_VERSION); });
	}

	public void reset() {
		transport = null;
		state = State.NONE;
		reloadState = ReloadState.IDLE;
		pending.clear();
		outgoing.clear();
		sentHooks.clear();
	}

	public State state() { return state; }
	public String reason() { return reason; }
	public String rootLabel() { return rootLabel; }
	public long maxFile() { return maxFile; }
	public String pluginVersion() { return pluginVersion; }
	public boolean busy() { return !outgoing.isEmpty(); }

	public void onNotice(Consumer<String> listener) { this.noticeListener = listener == null ? s -> {} : listener; }

	/** Called every client tick: sends queued upload chunks (about 1 MB per second). */
	public void tick() {
		for (int i = 0; i < 2 && !outgoing.isEmpty() && transport != null; i++) {
			byte[] f = outgoing.poll();
			transport.send(f);
			Runnable r = sentHooks.remove(f);
			if (r != null) r.run();
		}
	}

	private final Map<byte[], Runnable> sentHooks = new java.util.IdentityHashMap<>();

	// ───────────────────────────── requests ─────────────────────────────

	public void list(String path, Consumer<List<Entry>> ok, Consumer<Failure> err) {
		int id = register(new Request() {
			@Override void list(String p, List<Entry> entries) { done(this); ok.accept(entries); }
			@Override void error(Failure f) { done(this); err.accept(f); }
		});
		send(out -> { out.writeByte(C_LIST); out.writeInt(id); out.writeUTF(path); });
	}

	/** Downloads a file. progress gets 0..1. */
	public void read(String path, Consumer<Double> progress, java.util.function.BiConsumer<byte[], Long> ok, Consumer<Failure> err) {
		int id = register(new Request() {
			private byte[] buf;
			private long got;
			@Override void data(long total, long modified, long offset, byte[] bytes) {
				if (buf == null) buf = new byte[(int) total];
				System.arraycopy(bytes, 0, buf, (int) offset, bytes.length);
				got += bytes.length;
				if (progress != null) progress.accept(total == 0 ? 1.0 : got / (double) total);
				if (got >= total) { done(this); ok.accept(buf, modified); }
			}
			@Override void error(Failure f) { done(this); err.accept(f); }
		});
		send(out -> { out.writeByte(C_READ); out.writeInt(id); out.writeUTF(path); });
	}

	/**
	 * Uploads a file. expectedModified = the file's time when it was opened (-1 = overwrite whatever is there).
	 * validate = let the server refuse broken YAML / JSON.
	 */
	public void write(String path, byte[] data, long expectedModified, boolean validate, Consumer<Double> progress,
					  Consumer<Long> ok, Consumer<Failure> err) {
		int id = nextId++;
		int chunk = maxChunk;
		pending.put(id, new Request() {
			private boolean started;
			@Override void ok(String message, long modified) {
				if (!started) {
					started = true;
					for (int off = 0; off < data.length; off += chunk) {
						int len = Math.min(chunk, data.length - off);
						int o = off;
						byte[] f = frame(out -> { out.writeByte(C_WRITE_CHUNK); out.writeInt(id); out.write(data, o, len); });
						outgoing.add(f);
						if (progress != null) sentHooks.put(f, () -> progress.accept((o + len) / (double) Math.max(1, data.length)));
					}
					outgoing.add(frame(out -> { out.writeByte(C_WRITE_COMMIT); out.writeInt(id); }));
					if (progress != null) progress.accept(0.0);
					return;
				}
				done(this);
				ok.accept(modified);
			}
			@Override void error(Failure f) {
				done(this);
				outgoing.removeIf(b -> b.length >= 5 && idOf(b) == id);
				err.accept(f);
			}
		});
		send(out -> { out.writeByte(C_WRITE_BEGIN); out.writeInt(id); out.writeUTF(path); out.writeLong(data.length); out.writeLong(expectedModified); out.writeBoolean(validate); });
	}

	public void mkdir(String path, Consumer<String> ok, Consumer<Failure> err) { simple(C_MKDIR, ok, err, path); }
	public void delete(String path, Consumer<String> ok, Consumer<Failure> err) { simple(C_DELETE, ok, err, path); }
	public void rename(String from, String to, Consumer<String> ok, Consumer<Failure> err) { simple(C_RENAME, ok, err, from, to); }

	/**
	 * Reloads the plugin that owns this path. Every status line goes to messages ("Reloading X…", then the result);
	 * done runs once with the final line.
	 */
	public void reload(String path, Consumer<String> messages, Consumer<String> done, Consumer<Failure> err) {
		int id = register(new Request() {
			@Override void ok(String message, long modified) {
				messages.accept(message);
				if (!message.endsWith("…")) { done(this); done.accept(message); }
			}
			@Override void notice(String message) { done(this); messages.accept(message); done.accept(message); noticeListener.accept(message); }
			@Override void error(Failure f) { done(this); err.accept(f); }
		});
		send(out -> { out.writeByte(C_RELOAD); out.writeInt(id); out.writeUTF(path); });
	}

	/** Cancels everything that is still waiting (used when a screen is closed mid-transfer). */
	public void cancelUploads() {
		outgoing.clear();
		sentHooks.clear();
	}

	private void simple(byte op, Consumer<String> ok, Consumer<Failure> err, String... args) {
		int id = register(new Request() {
			@Override void ok(String message, long modified) { done(this); ok.accept(message); }
			@Override void error(Failure f) { done(this); err.accept(f); }
		});
		send(out -> {
			out.writeByte(op); out.writeInt(id);
			for (String a : args) out.writeUTF(a);
		});
	}

	// ───────────────────────────── plumbing ─────────────────────────────

	private interface Writer { void write(DataOutputStream out) throws IOException; }

	private abstract static class Request {
		void hello(boolean allowed, String reason, String root, int chunk, long max, String version) {}
		void list(String path, List<Entry> entries) {}
		void data(long total, long modified, long offset, byte[] bytes) {}
		void ok(String message, long modified) {}
		void error(Failure f) {}
		void notice(String message) {}
	}

	private int register(Request r) {
		int id = nextId++;
		pending.put(id, r);
		return id;
	}

	private void done(Request r) {
		pending.values().remove(r);
	}

	private static int idOf(byte[] frame) {
		return ((frame[1] & 0xFF) << 24) | ((frame[2] & 0xFF) << 16) | ((frame[3] & 0xFF) << 8) | (frame[4] & 0xFF);
	}

	private static byte[] frame(Writer w) {
		try {
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			try (DataOutputStream out = new DataOutputStream(bos)) { w.write(out); }
			return bos.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private void send(Writer w) {
		if (transport == null) {
			return;
		}
		transport.send(frame(w));
	}

	/** Drops Java class names and "See https://…" tails from parser errors so they read like sentences. */
	static String clean(String msg) {
		String m = msg.replaceAll("(?:[a-z]\\w*\\.)+[A-Z]\\w*(?:Exception|Error): ", "");
		m = m.replaceAll("\\s*See https?://\\S+", "");
		m = m.replace("\r", "").trim();
		return m.isEmpty() ? msg : m;
	}

	/** A message from the server. */
	public void handle(byte[] message) {
		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(message))) {
			byte op = in.readByte();
			int id = in.readInt();
			Request r = pending.get(id);
			switch (op) {
				case S_HELLO -> {
					int proto = in.readInt();
					boolean allowed = in.readBoolean();
					String why = in.readUTF();
					String root = in.readUTF();
					int chunk = in.readInt();
					long max = in.readLong();
					String version = in.readUTF();
					if (proto != PROTOCOL) { allowed = false; why = "Mod and plugin versions don't match — update the older one."; }
					if (r != null) { r.hello(allowed, why, root, chunk, max, version); done(r); }
				}
				case S_LIST -> {
					String path = in.readUTF();
					int n = in.readInt();
					List<Entry> list = new ArrayList<>(n);
					for (int i = 0; i < n; i++) list.add(new Entry(in.readUTF(), in.readBoolean(), in.readLong(), in.readLong(), in.readUTF()));
					if (r != null) r.list(path, list);
				}
				case S_DATA -> {
					long total = in.readLong(), modified = in.readLong(), offset = in.readLong();
					int len = in.readInt();
					byte[] bytes = new byte[len];
					in.readFully(bytes);
					if (r != null) r.data(total, modified, offset, bytes);
				}
				case S_OK -> {
					String msg = in.readUTF();
					long modified = in.readLong();
					if (r != null) r.ok(msg, modified);
				}
				case S_ERROR -> {
					String msg = in.readUTF();
					int line = in.readInt();
					if (r != null) r.error(new Failure(clean(msg), line));
				}
				case S_STATE -> {
					boolean active = in.readBoolean();
					String title = in.readUTF();
					int step = in.readInt(), total = in.readInt();
					String label = in.readUTF();
					boolean holding = in.readBoolean();
					if (reloadState.active() && !active) reloadsFinished++;
					long since = active && reloadState.active() ? reloadState.since() : System.currentTimeMillis();
					reloadState = new ReloadState(active, title, step, total, label, holding, since);
				}
				case S_NOTICE -> {
					String msg = in.readUTF();
					if (r != null) r.notice(msg); else noticeListener.accept(msg);
				}
				default -> {}
			}
		} catch (IOException ignored) {
		}
	}
}
