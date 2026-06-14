package com.coloryr.allmusic.server.core.music;

import com.coloryr.allmusic.codec.KtvLyricObj;
import com.coloryr.allmusic.server.core.objs.music.LyricItemObj;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LyricSave {
    protected boolean haveLyric;
    protected LyricItemObj now;
    private Map<Long, LyricItemObj> lyric;
    private Map<Long, KtvLyricObj> klyric;
    private KtvLyricObj ktvNow;

    public LyricSave() {
        haveLyric = false;
        lyric = new HashMap<>();
    }

    public KtvLyricObj getKtvNow() {
        return ktvNow;
    }

    public LyricItemObj getNow() {
        return now;
    }

    public void setKlyric(Map<Long, KtvLyricObj> klyric) {
        this.klyric = klyric;
    }

    public boolean isHaveLyric() {
        return haveLyric;
    }

    public void setHaveLyric(boolean haveLyric) {
        this.haveLyric = haveLyric;
    }

    public String getLyric() {
        return now.lyric;
    }

    public void setLyric(Map<Long, LyricItemObj> lyric) {
        this.lyric = lyric;
    }

    public String getTlyric() {
        return now.tlyric;
    }

    public List<LyricItemObj> getWindow(long playNow, int before, int after) {
        List<LyricItemObj> list = new ArrayList<>();
        if (lyric == null || lyric.isEmpty()) {
            return list;
        }

        for (LyricItemObj item : lyric.values()) {
            if (item != null) {
                list.add(item);
            }
        }
        list.sort(Comparator.comparingLong(item -> item.start));
        if (list.isEmpty()) {
            return list;
        }

        int current = 0;
        long nowStart = now == null ? Long.MIN_VALUE : now.start;
        for (int i = 0; i < list.size(); i++) {
            LyricItemObj item = list.get(i);
            if (item.start == nowStart) {
                current = i;
                break;
            }
            if (item.start <= playNow) {
                current = i;
            }
        }

        int from = Math.max(0, current - before);
        int to = Math.min(list.size(), current + after + 1);
        List<LyricItemObj> window = new ArrayList<>();
        for (int i = from; i < to; i++) {
            window.add(list.get(i).copy());
        }
        return window;
    }

    public boolean ktvGetNext(long time) {
        if (klyric == null)
            return false;

        KtvLyricObj temp = klyric.get(time);
        if (temp != null) {
            ktvNow = temp;
            return true;
        }

        return false;
    }

    public boolean lyricGetNext(long playNow) {
        if (lyric == null)
            return false;

        LyricItemObj temp = lyric.get(playNow);
        if (temp != null && now != temp) {
            if (ktvNow != null) {
                long time = Math.abs(ktvNow.start - temp.start);
                KtvLyricObj.KtvItem start = ktvNow.items.get(0);
                if (time > 500 && (start != null && !temp.lyric.startsWith(start.key))) {
                    ktvNow = null;
                }
            }

            now = temp.copy();
            if (now.tlyric == null) {
                now.tlyric = "";
            }
            return true;
        }

        return false;
    }
}
