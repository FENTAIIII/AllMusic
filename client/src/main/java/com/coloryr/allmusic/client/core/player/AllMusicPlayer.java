package com.coloryr.allmusic.client.core.player;

import com.coloryr.allmusic.client.core.AllMusicCore;
import com.coloryr.allmusic.client.core.objs.PlayTaskObj;
import com.coloryr.allmusic.client.core.player.decoder.BuffPack;
import com.coloryr.allmusic.client.core.player.decoder.IDecoder;
import com.coloryr.allmusic.client.core.player.decoder.m4a.M4ADecoder;
import com.coloryr.allmusic.client.core.player.decoder.mp3.Mp3Decoder;
import com.coloryr.allmusic.client.core.player.decoder.ogg.OggDecoder;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.io.CloseMode;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Stack;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class AllMusicPlayer extends InputStream {

    private final Stack<PlayTaskObj> tasks = new Stack<>();
    private final Semaphore semaphore = new Semaphore(0);
    private final Semaphore semaphore1 = new Semaphore(0);

    private PlayTaskObj nowTask;
    private CloseableHttpResponse response;
    private BufferedInputStream content;
    private boolean isClose = false;
    private boolean reload = false;
    private volatile boolean needReload = false;
    private IDecoder decoder;
    private boolean isPlay = false;
    private boolean wait = false;
    private int index = -1;
    private int frequency;
    private int channels;
    private IntBuffer source;
    private long local;
    private boolean isRun;
    private ScheduledExecutorService scheduler;
    private final float[] spectrum = new float[64];

    public AllMusicPlayer(IntBuffer source) {
        try {
            this.source = source;
            new Thread(this::run, "allmusic_run").start();
            scheduler = Executors.newSingleThreadScheduledExecutor();
            scheduler.scheduleAtFixedRate(this::run1, 0, 10, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void run1() {
        if (isPlay && nowTask != null) {
            nowTask.time += 10;
        }
    }

    public boolean isPlay() {
        return isPlay;
    }

    public float[] getSpectrum() {
        synchronized (spectrum) {
            return spectrum.clone();
        }
    }

    private void updateSpectrum(BuffPack output) {
        if (output == null || output.buff == null || output.len < 2) {
            return;
        }
        synchronized (spectrum) {
            int sampleCount = output.len / 2;
            int samplesPerBand = Math.max(1, sampleCount / spectrum.length);
            for (int band = 0; band < spectrum.length; band++) {
                int start = band * samplesPerBand;
                int end = Math.min(sampleCount, start + samplesPerBand);
                long sum = 0;
                int count = 0;
                for (int i = start; i < end; i++) {
                    int byteIndex = i * 2;
                    if (byteIndex + 1 >= output.len) {
                        break;
                    }
                    int lo = output.buff[byteIndex] & 0xFF;
                    int hi = output.buff[byteIndex + 1];
                    short sample = (short) ((hi << 8) | lo);
                    sum += Math.abs(sample);
                    count++;
                }
                float value = count == 0 ? 0.0f : Math.min(1.0f, (sum / (float) count) / 18000.0f);
                spectrum[band] = spectrum[band] * 0.72f + value * 0.28f;
            }
        }
    }

    public void setTime(int time) {
        if (nowTask == null) {
            return;
        }
        String url = nowTask.url;
        closePlayer();
        PlayTaskObj task = new PlayTaskObj();
        task.url = url;
        task.time = time;
        tasks.push(task);
        semaphore.release();
    }

    public void connect() throws IOException {
        streamClose();
        HttpGet request = new HttpGet(nowTask.url);
        request.setHeader("Range", "bytes=" + local + "-");
        response = AllMusicCore.client.execute(request);
        int statusCode = response.getCode();
        if (statusCode < 200 || statusCode >= 400) {
            throw new IOException("Unexpected code " + statusCode);
        }
        HttpEntity entity = response.getEntity();
        if (entity == null) {
            throw new IOException("Response entity is null");
        }
        content = new BufferedInputStream(entity.getContent());
    }

    private void resetSource() {
        if (index != -1) {
            AL10.alSourceStop(index);
            AL10.alSourcei(index, AL10.AL_BUFFER, AL10.AL_NONE);

            int queued;
            do {
                queued = AL10.alGetSourcei(index, AL10.AL_BUFFERS_QUEUED);
                if (queued > 0) {
                    int buffer = AL10.alSourceUnqueueBuffers(index);
                    if (buffer != 0) {
                        AL10.alDeleteBuffers(buffer);
                    }
                }
            } while (queued > 0);

            AL10.alSourcef(index, AL10.AL_GAIN, AllMusicCore.bridge.getVolume());
            AL10.alSourcef(index, AL10.AL_PITCH, 1.0f);
        }
    }

    private void run() {
        if (isRun) {
            return;
        }
        isRun = true;
        while (true) {
            try {
                semaphore.acquire();

                if (index == -1) {
                    index = AllMusicCore.obtainSource();
                    if (index <= 0) {
                        if (source != null) {
                            index = source.get(0);
                        }
                        if (index <= 0) {
                            AllMusicCore.bridge.sendMessage("§c音频源创建失败，无法播放音乐");
                            index = -1;
                            continue;
                        }
                    }
                }

                resetSource();

                nowTask = tasks.pop();
                if (nowTask == null || nowTask.url == null || nowTask.url.isEmpty()) continue;
                tasks.clear();
                try {
                    local = 0;
                    connect();
                } catch (Exception e) {
                    e.printStackTrace();
                    AllMusicCore.bridge.sendMessage("获取音乐失败");
                    continue;
                }

                byte[] head = new byte[4];
                content.mark(4);
                content.read(head);
                content.reset();

                if (head[0] == 0 && head[1] == 0 && head[2] == 0 && head[3] == 0x1c) {
                    decoder = new M4ADecoder(this);
                } else if (head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
                    decoder = new Mp3Decoder(this);
                } else if (head[0] == (byte) 0xFF && head[1] == (byte) 0xFB) {
                    decoder = new Mp3Decoder(this);
                } else {
                    decoder = new OggDecoder(this);
                }

                if (!decoder.set()) {
                    AllMusicCore.bridge.sendMessage("不支持这样的文件播放");
                    continue;
                }

                isPlay = true;
                frequency = decoder.getOutputFrequency();
                channels = decoder.getOutputChannels();
                if (channels != 1 && channels != 2) continue;
                if (nowTask.time != 0) {
                    decoder.set(nowTask.time);
                }
                reload = false;
                isClose = false;
                needReload = false;

                while (true) {
                    try {
                        if (isClose || needReload) break;

                        while (AL10.alGetSourcei(index, AL10.AL_BUFFERS_QUEUED) < AllMusicCore.config.queueSize) {
                            if (isClose || needReload) break;
                            BuffPack output = decoder.decodeFrame();
                            if (output == null) break;
                            updateSpectrum(output);
                            ByteBuffer byteBuffer = BufferUtils.createByteBuffer(output.len)
                                    .put(output.buff, 0, output.len);
                            ((Buffer) byteBuffer).flip();

                            IntBuffer intBuffer = BufferUtils.createIntBuffer(1);
                            AL10.alGenBuffers(intBuffer);
                            int buffer = intBuffer.get(0);

                            if (buffer == 0) continue;

                            AL10.alBufferData(
                                    buffer,
                                    channels == 1 ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16,
                                    byteBuffer,
                                    frequency);

                            AL10.alSourceQueueBuffers(index, buffer);

                            if (AL10.alGetSourcei(index, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
                                AL10.alSourcePlay(index);
                            }
                        }

                        float temp = AllMusicCore.bridge.getVolume();
                        float now = AL10.alGetSourcef(index, AL10.AL_GAIN);
                        if (now != temp) {
                            AL10.alSourcef(index, AL10.AL_GAIN, temp);
                        }

                        int processed = AL10.alGetSourcei(index, AL10.AL_BUFFERS_PROCESSED);
                        for (int i = 0; i < processed; i++) {
                            int buffer = AL10.alSourceUnqueueBuffers(index);
                            if (buffer != 0) {
                                AL10.alDeleteBuffers(buffer);
                            }
                        }

                        Thread.sleep(5);
                    } catch (Exception e) {
                        if (!isClose) {
                            e.printStackTrace();
                        }
                        break;
                    }
                }

                streamClose();
                decodeClose();

                try {
                    while (!isClose && !needReload && AL10.alGetSourcei(index, AL10.AL_SOURCE_STATE) == AL10.AL_PLAYING) {
                        Thread.sleep(50);
                    }
                } catch (Exception ignored) {
                }

                if (!reload) {
                    wait = true;
                    if (semaphore1.tryAcquire(500, TimeUnit.MILLISECONDS)) {
                        if (reload) {
                            try {
                                AL10.alSourceStop(index);
                                AL10.alSourcei(index, AL10.AL_BUFFER, AL10.AL_NONE);
                                int queued = AL10.alGetSourcei(index, AL10.AL_BUFFERS_QUEUED);
                                while (queued > 0) {
                                    int buffer = AL10.alSourceUnqueueBuffers(index);
                                    if (buffer != 0) {
                                        AL10.alDeleteBuffers(buffer);
                                    }
                                    queued--;
                                }
                            } catch (Exception ignored) {
                            }
                            index = -1;
                            tasks.push(nowTask);
                            semaphore.release();
                            continue;
                        }
                    }
                    isPlay = false;

                    AL10.alSourceStop(index);
                    AL10.alSourcei(index, AL10.AL_BUFFER, AL10.AL_NONE);
                    int queued = AL10.alGetSourcei(index, AL10.AL_BUFFERS_QUEUED);
                    while (queued > 0) {
                        int buffer = AL10.alSourceUnqueueBuffers(index);
                        if (buffer != 0) {
                            AL10.alDeleteBuffers(buffer);
                        }
                        queued--;
                    }
                    index = -1;
                } else {
                    try {
                        AL10.alSourceStop(index);
                        AL10.alSourcei(index, AL10.AL_BUFFER, AL10.AL_NONE);
                        int queued = AL10.alGetSourcei(index, AL10.AL_BUFFERS_QUEUED);
                        while (queued > 0) {
                            int buffer = AL10.alSourceUnqueueBuffers(index);
                            if (buffer != 0) {
                                AL10.alDeleteBuffers(buffer);
                            }
                            queued--;
                        }
                    } catch (Exception ignored) {
                    }
                    index = -1;
                    tasks.push(nowTask);
                    semaphore.release();
                }
            } catch (Exception e) {
                e.printStackTrace();
                index = -1;
                isPlay = false;
            }
        }
    }

    public void tick() {
        if (wait) {
            wait = false;
            semaphore1.release();
        }
    }

    public void closePlayer() {
        isClose = true;
        nowTask = null;
    }

    public void setMusic(String url) {
        closePlayer();
        PlayTaskObj taskObj = new PlayTaskObj();
        taskObj.time = 0;
        taskObj.url = url;
        tasks.push(taskObj);
        semaphore.release();
    }

    private void streamClose() throws IOException {
        if (response != null) {
            response.close(CloseMode.IMMEDIATE);
            response = null;
        }
        if (content != null) {
            content.close();
            content = null;
        }
    }

    private void decodeClose() throws Exception {
        if (decoder != null) {
            decoder.close();
            decoder = null;
        }
    }

    @Override
    public int read() throws IOException {
        local++;
        return content.read();
    }

    @Override
    public int read(byte[] buf) throws IOException {
        int temp = content.read(buf);
        local += temp;
        return temp;
    }

    @Override
    public long skip(long n) throws IOException {
        if (n <= 2048) {
            long temp = content.skip(n);
            local += temp;
            return temp;
        } else {
            local += n;
            connect();
        }
        return n;
    }

    @Override
    public synchronized int read(byte[] buf, int off, int len) throws IOException {
        try {
            int temp = content.read(buf, off, len);
            local += temp;
            return temp;
        } catch (SocketTimeoutException | SocketException ex) {
            connect();
            return this.read(buf, off, len);
        }
    }

    @Override
    public synchronized int available() throws IOException {
        return content.available();
    }

    @Override
    public void close() throws IOException {
        streamClose();
    }

    public void setLocal(long local) throws IOException {
        streamClose();
        this.local = local;
        connect();
    }

    public void setReload() {
        if (isPlay) {
            reload = true;
            isClose = true;
        }
        needReload = true;
        index = -1;
    }
}
