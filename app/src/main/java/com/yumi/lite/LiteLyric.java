package com.yumi.lite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** LRC 解析：支持一行多个时间戳、[mm:ss.xx]、翻译行。 */
public final class LiteLyric {

    public static class Line {
        public int time;
        public String text = "";
        public String trans = "";
    }

    private static final Pattern STAMP = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");

    private LiteLyric() { }

    public static List<Line> parse(String lrc, String transLrc) {
        List<Line> out = new ArrayList<Line>();
        if (lrc == null || lrc.trim().length() == 0) return out;
        String[] rows = lrc.replace("\r", "").split("\n");
        for (int i = 0; i < rows.length; i++) {
            String row = rows[i].trim();
            if (row.length() == 0) continue;
            Matcher m = STAMP.matcher(row);
            List<Integer> times = new ArrayList<Integer>();
            int end = 0;
            while (m.find()) {
                int min = Integer.parseInt(m.group(1));
                int sec = Integer.parseInt(m.group(2));
                int frac = 0;
                if (m.group(3) != null) {
                    String f = m.group(3);
                    if (f.length() == 1) frac = Integer.parseInt(f) * 100;
                    else if (f.length() == 2) frac = Integer.parseInt(f) * 10;
                    else frac = Integer.parseInt(f.substring(0, 3));
                }
                times.add(min * 60000 + sec * 1000 + frac);
                end = m.end();
            }
            if (times.isEmpty()) continue;
            String text = row.substring(end).trim();
            if (text.length() == 0) continue;
            for (int t = 0; t < times.size(); t++) {
                Line line = new Line();
                line.time = times.get(t);
                line.text = text;
                out.add(line);
            }
        }
        Collections.sort(out, new Comparator<Line>() {
            public int compare(Line a, Line b) { return a.time - b.time; }
        });
        if (transLrc != null && transLrc.trim().length() > 0) {
            List<Line> tr = parse(transLrc, null);
            for (int i = 0; i < out.size(); i++) {
                Line a = out.get(i);
                for (int j = 0; j < tr.size(); j++) {
                    if (Math.abs(tr.get(j).time - a.time) < 120) {
                        a.trans = tr.get(j).text;
                        break;
                    }
                }
            }
        }
        return out;
    }

    public static int indexAt(List<Line> lines, int ms) {
        if (lines == null || lines.isEmpty()) return -1;
        int lo = 0, hi = lines.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).time <= ms) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }
}
