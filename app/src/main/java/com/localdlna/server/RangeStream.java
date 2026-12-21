package com.localdlna.server;

import android.os.ParcelFileDescriptor;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Streams [start, start+length) of a file using a large read buffer.
 * Seeks via FileChannel so HTTP Range requests resume instantly.
 */
public class RangeStream extends InputStream {
    private static final int BUF = 128 * 1024;

    public final String ip;
    private final ParcelFileDescriptor pfd;
    private final FileInputStream fis;
    private final FileChannel ch;
    private final DeviceRegistry reg;
    private final DeviceRegistry.Device dev;
    private final ByteBuffer buf = ByteBuffer.allocate(BUF);
    private long remaining;
    private volatile boolean closed;

    public RangeStream(ParcelFileDescriptor pfd, long start, long length, DeviceRegistry reg,
                       DeviceRegistry.Device dev) throws IOException {
        this.pfd = pfd;
        this.fis = new FileInputStream(pfd.getFileDescriptor());
        this.ch = fis.getChannel();
        this.ch.position(start);
        this.remaining = length;
        this.reg = reg;
        this.dev = dev;
        this.ip = dev.ip;
        buf.limit(0);
        reg.register(this);
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        return n <= 0 ? -1 : (one[0] & 0xff);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (closed) throw new IOException("stream closed");
        if (remaining <= 0) return -1;
        if (!buf.hasRemaining()) {
            buf.clear();
            if (remaining < BUF) buf.limit((int) remaining);
            int n = ch.read(buf);
            if (n <= 0) return -1;
            buf.flip();
        }
        int n = (int) Math.min(Math.min(len, buf.remaining()), remaining);
        buf.get(b, off, n);
        remaining -= n;
        dev.bytes.addAndGet(n);
        reg.totalBytes.addAndGet(n);
        return n;
    }

    @Override
    public int available() { return (int) Math.min(remaining, buf.remaining()); }

    /** Called from the UI thread to terminate an active stream (Kick). */
    public void kill() { closeQuietly(); }

    private void closeQuietly() {
        if (closed) return;
        closed = true;
        reg.unregister(this);
        try { ch.close(); } catch (Exception ignored) { }
        try { fis.close(); } catch (Exception ignored) { }
        try { pfd.close(); } catch (Exception ignored) { }
    }

    @Override
    public void close() { closeQuietly(); }
}
