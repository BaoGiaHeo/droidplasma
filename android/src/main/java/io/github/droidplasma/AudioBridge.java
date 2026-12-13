package io.github.droidplasma;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.File;
import java.io.InputStream;

/** Đọc âm thanh PCM từ PulseAudio trong Linux (qua unix socket) và phát bằng loa Android. */
final class AudioBridge extends Thread {
    private final File socket;
    private volatile boolean stopped;
    private volatile LocalSocket current;

    AudioBridge(File socket) {
        this.socket = socket;
    }

    void shutdown() {
        stopped = true;
        LocalSocket s = current;
        if (s != null) {
            try {
                s.shutdownInput();
                s.close();
            } catch (Exception ignored) {
            }
        }
        interrupt();
    }

    @Override
    public void run() {
        int rate = 48000;
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(min * 2, 16384))
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build();
        track.play();
        byte[] buf = new byte[4096];
        while (!stopped) {
            try (LocalSocket s = new LocalSocket()) {
                s.connect(new LocalSocketAddress(socket.getPath(), LocalSocketAddress.Namespace.FILESYSTEM));
                current = s;
                InputStream in = s.getInputStream();
                int pending = 0, n;
                while (!stopped && (n = in.read(buf, pending, buf.length - pending)) > 0) {
                    pending += n;
                    int whole = pending & ~3; // mỗi khung stereo 16-bit = 4 byte
                    track.write(buf, 0, whole);
                    System.arraycopy(buf, whole, buf, 0, pending - whole);
                    pending -= whole;
                }
            } catch (Exception e) {
                // PulseAudio chưa sẵn sàng: thử lại
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                break;
            }
        }
        track.release();
    }
}
