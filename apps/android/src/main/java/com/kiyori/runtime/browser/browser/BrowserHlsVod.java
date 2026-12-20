package com.kiyori.runtime.browser.browser;

import com.kiyori.platform.protocol.HlsAttributes;
import com.kiyori.platform.protocol.HlsByteRange;
import com.kiyori.platform.protocol.HlsManifest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 先遍历完整时间线计算原始偏移，再按组重建保留的 VOD。未删除分片时原文返回。 */
final class BrowserHlsVod {
    interface GroupSelector {
        Set<Integer> remove(Map<Integer, Double> durations);
    }

    private static final class Key {
        final String tag;
        final boolean needsSequence;
        final boolean supported;

        Key(String tag) {
            this.tag = tag;
            HlsAttributes fields = HlsAttributes.parse(tag);
            String method = fields.required("METHOD");
            supported = "NONE".equals(method) || "AES-128".equals(method);
            needsSequence = "AES-128".equals(method) && fields.value("IV") == null;
        }

        String at(Long sequence) {
            require(supported, "广告过滤不支持此 HLS 加密方法");
            if (!needsSequence) return tag;
            // 删除分片后仍使用原媒体序号。初始化段没有媒体序号，不能推断。
            require(sequence != null, "加密初始化段需要明确 IV");
            String hex = Long.toHexString(sequence);
            return tag + ",IV=0x" + "00000000000000000000000000000000".substring(hex.length()) + hex;
        }
    }

    private static final class Init {
        final String tag;
        final Key key;

        Init(String tag, Key key) {
            this.tag = tag;
            this.key = key;
        }
    }

    private static final class Segment {
        final int group;
        final double duration;
        final List<String> lines;
        final Init init;
        final Key key;
        final long sequence;

        Segment(BrowserHlsVod input) {
            group = input.group;
            duration = input.duration;
            lines = input.pending;
            init = input.init;
            key = input.key;
            sequence = input.sequence;
        }
    }

    private final List<String> headers = new ArrayList<>();
    private final List<Segment> segments = new ArrayList<>();
    private final Map<Integer, Double> durations = new LinkedHashMap<>();
    private final HlsByteRange.Cursor mediaRanges = new HlsByteRange.Cursor();
    private final HlsByteRange.Cursor initRanges = new HlsByteRange.Cursor();
    private final int limit;
    private List<String> pending = new ArrayList<>();
    private Key key;
    private Init init;
    private int group;
    private long sequence;
    private boolean sawSequence;
    private boolean ended;
    private double duration;
    private int rangeIndex = -1;

    private BrowserHlsVod(int limit) {
        this.limit = limit;
    }

    static String filter(String content, int limit, GroupSelector selector) {
        BrowserHlsVod input = new BrowserHlsVod(limit);
        HlsManifest.mapLines(content, raw -> {
            input.accept(raw.trim());
            return null;
        });
        require(input.ended && !input.segments.isEmpty(), "广告过滤只支持完整 VOD 清单");
        require(input.pending.isEmpty(), "HLS 清单末尾分片不完整");
        if (input.durations.size() == 1) return content;
        Set<Integer> removed = selector.remove(input.durations);
        return removed.isEmpty() ? content : input.render(removed);
    }

    private void accept(String line) {
        if (line.isEmpty()) return;
        if (!line.startsWith("#")) {
            finishSegment(line);
            return;
        }
        switch (HlsManifest.tagName(line)) {
            case "#EXT-X-ENDLIST":
                ended = true;
                break;
            case "#EXT-X-PART":
            case "#EXT-X-SKIP":
                throw new IllegalArgumentException("广告过滤不支持部分或增量 HLS 清单");
            case "#EXT-X-DISCONTINUITY":
                require(duration == 0, "HLS 分片缺少 URI");
                group++;
                break;
            case "#EXT-X-MEDIA-SEQUENCE":
                require(!sawSequence && segments.isEmpty(), "HLS 媒体序号重复或位置无效");
                sequence = Long.parseLong(value(line));
                require(sequence >= 0, "HLS 媒体序号无效");
                sawSequence = true;
                break;
            case "#EXT-X-DISCONTINUITY-SEQUENCE":
            case "#EXT-X-TARGETDURATION":
                break; // 仅重建时替换
            case "#EXT-X-KEY":
                key = new Key(line);
                break;
            case "#EXT-X-MAP":
                HlsAttributes map = HlsAttributes.parse(line);
                HlsByteRange range = initRanges.accept(map.required("URI"), map.value("BYTERANGE"));
                init = new Init(range == null ? line : map.replace("BYTERANGE", range.explicit()), key);
                break;
            case "#EXTINF":
                require(duration == 0, "HLS 分片缺少 URI");
                String raw = value(line);
                int comma = raw.indexOf(',');
                duration = Double.parseDouble(comma < 0 ? raw : raw.substring(0, comma));
                require(Double.isFinite(duration) && duration > 0 && duration <= Integer.MAX_VALUE, "HLS 分片时长无效");
                pending.add(line);
                break;
            case "#EXT-X-BYTERANGE":
                require(rangeIndex < 0, "HLS 分片字节范围重复");
                rangeIndex = pending.size();
                pending.add(line);
                break;
            case "#EXT-X-PROGRAM-DATE-TIME":
            case "#EXT-X-GAP":
            case "#EXT-X-BITRATE":
                pending.add(line);
                break;
            default:
                if (duration > 0) pending.add(line);
                else headers.add(line);
        }
    }

    private void finishSegment(String line) {
        require(duration > 0, "HLS 分片缺少时长");
        require(segments.size() < limit, "广告过滤分片数量超过上限");
        HlsByteRange range = mediaRanges.accept(line, rangeIndex < 0 ? null : value(pending.get(rangeIndex)));
        if (range != null) pending.set(rangeIndex, "#EXT-X-BYTERANGE:" + range.explicit());
        pending.add(line);
        segments.add(new Segment(this));
        durations.merge(group, duration, Double::sum);
        pending = new ArrayList<>();
        rangeIndex = -1;
        duration = 0;
        sequence = Math.addExact(sequence, 1);
    }

    private String render(Set<Integer> removed) {
        double longest = 0;
        for (Segment segment : segments) {
            if (!removed.contains(segment.group)) longest = Math.max(longest, segment.duration);
        }
        require(longest > 0, "广告过滤后没有剩余分片");
        HlsManifest.Lines result = new HlsManifest.Lines();
        headers.forEach(result::append);
        result.append("#EXT-X-MEDIA-SEQUENCE:0");
        result.append("#EXT-X-TARGETDURATION:" + (int) Math.ceil(longest));
        int previousGroup = -1;
        Init activeInit = null;
        String activeKey = null;
        for (Segment segment : segments) {
            if (removed.contains(segment.group)) continue;
            if (previousGroup != -1 && previousGroup != segment.group) result.append("#EXT-X-DISCONTINUITY");
            previousGroup = segment.group;
            // MAP 使用声明它时的 KEY。切换媒体 KEY 不应重新解释已经生效的初始化段。
            if (segment.init != null && activeInit != segment.init) {
                activeInit = segment.init;
                String initKey = keyAt(activeInit.key, null);
                if (!Objects.equals(activeKey, initKey) && initKey != null) result.append(initKey);
                activeKey = initKey;
                result.append(activeInit.tag);
            }
            String mediaKey = keyAt(segment.key, segment.sequence);
            if (!Objects.equals(activeKey, mediaKey) && mediaKey != null) result.append(mediaKey);
            activeKey = mediaKey;
            segment.lines.forEach(result::append);
        }
        result.append("#EXT-X-ENDLIST");
        result.append("");
        return result.toString();
    }

    private static String keyAt(Key key, Long sequence) {
        return key == null ? null : key.at(sequence);
    }

    private static String value(String line) {
        int colon = line.indexOf(':');
        require(colon > 0 && colon + 1 < line.length(), "HLS 标签缺少值");
        return line.substring(colon + 1).trim();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
