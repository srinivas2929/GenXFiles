package in.genxworld.files.net;

/** Where requests go: the real server (plugin channel) or, in tests, a local folder. */
public interface Transport {
	void send(byte[] data);
}
