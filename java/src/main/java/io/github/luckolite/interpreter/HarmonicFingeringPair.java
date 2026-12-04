package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.PrintedFingeringDigits.HarmonicStack;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

final class HarmonicFingeringPair {
    private HarmonicFingeringPair() {}

    record Fingers(int touch, int base) {}

    static Fingers read(byte[] ink,int width,int height,float x,float near,float far,float gap,boolean trimVerifiedStem) {
        int left=Math.round(x-.86f*gap),right=Math.round(x+.86f*gap);
        int top=Math.round(Math.min(near,far)),bottom=Math.round(Math.max(near,far));
        if(left<0||right>=width||top<0||bottom>=height||bottom-top>gap*4.6f) return null;
        var glyphs=new ArrayList<RawNumeralComponents.Component>();
        for(var glyph:RawNumeralComponents.captureLongWindow(ink,width,height,left,top,right,bottom).components()){
            float center=(glyph.left+glyph.right)*.5f;
            int h=glyph.bottom-glyph.top+1;
            if((glyph.top>top||trimVerifiedStem&&glyph.top==top)&&glyph.bottom<bottom&&Math.abs(center-x)<gap*.35f&&h>=gap*.67f&&h<=gap*1.36f)
                glyphs.add(glyph);
        }
        if(glyphs.size()!=2)return null;
        glyphs.sort(Comparator.comparingInt(glyph->glyph.top));
        var first=glyphs.get(0);var second=glyphs.get(1);
        if(second.top-first.bottom<gap*.12f||second.top-first.bottom>gap*.64f)return null;
        int touch=digit(ink,width,height,first),base=digit(ink,width,height,second);
        return base>=0&&touch>base&&touch<=4?new Fingers(touch,base):null;
    }

    private static int digit(byte[] ink,int width,int height,RawNumeralComponents.Component glyph){
        if(TripletRhythmDetector.fingerOne(ink,width,glyph))return 1;
        if(TripletRhythmDetector.isIsolatedThree(glyph,width))return 3;
        var d=JoinedDigitTemplates.inspect(ink,width,height,new BitSet(),glyph.left,glyph.top,glyph.right,glyph.bottom,()->{});
        return d==null?-1:d.digit();
    }

    static HarmonicStack readHarmonicStack(byte[] original, byte[] normalized, int width, int height,
            float x, float gap, int l, int t, int r, int b, int code) {
        if (l < 0 || r >= width || t < 0 || b >= height || r - l < gap || r - l > gap * 2.45
                || b - t < gap * 2.15 || b - t > gap * 4 || (r - l + 1L) * (b - t + 1) > 16_384) return null;
        var raw = OctaveFingeringEvidence.stackComponents(original, width, height, l, t, r, b, gap, 154);
        var norm = OctaveFingeringEvidence.stackComponents(normalized, width, height, l, t, r, b, gap, 154);
        if (code / 10 == 4 && raw.size() == 3 && norm.size() == 3) {
            raw = OctaveFingeringEvidence.stackComponents(original, width, height, l, t, r, b, gap, 175);
            norm = OctaveFingeringEvidence.stackComponents(normalized, width, height, l, t, r, b, gap, 175);
        }
        if (raw.size() != 2 || norm.size() != 2 || !OctaveFingeringEvidence.sameStack(raw, norm)) return null;
        var upper = raw.get(0);
        var lower = raw.get(1);
        if (lower.top - upper.bottom < gap * .10 || lower.top - upper.bottom > gap * .65
                || Math.abs(upper.left + upper.right - lower.left - lower.right) > .56 * gap
                || raw.stream().anyMatch(c -> !withinHarmonicStack(c, l, t, r, b, gap, x))
                || norm.stream().anyMatch(c -> !withinHarmonicStack(c, l, t, r, b, gap, x))) return null;
        int stopped = code % 10, touch = code / 10;
        if (!harmonicStackDigit(original, width, height, l, t, r, b, gap, x, raw, 1, stopped)
                || !harmonicStackDigit(normalized, width, height, l, t, r, b, gap, x, norm, 1, stopped))
            return null;
        boolean provedTouch = harmonicStackDigit(original, width, height, l, t, r, b, gap, x, raw, 0, touch)
                && harmonicStackDigit(normalized, width, height, l, t, r, b, gap, x, norm, 0, touch);
        return new HarmonicStack(touch, stopped, provedTouch, raw, norm);
    }

    private static boolean withinHarmonicStack(RawNumeralComponents.Component glyph, int l, int t, int r, int b,
            double gap, double x) {
        double h = (glyph.bottom - glyph.top + 1) / gap;
        return glyph.left > l && glyph.right < r && glyph.top > t && glyph.bottom < b
                && h >= .83 && h <= 1.35 && Math.abs((glyph.left + glyph.right) * .5 - x) <= .48 * gap;
    }

    private static boolean harmonicStackDigit(byte[] ink, int width, int height, int l, int t, int r, int b,
            double gap, double x, List<RawNumeralComponents.Component> owners, int row, int digit) {
        for (int threshold : new int[] {154, 165, 135, 125}) {
            var glyphs = threshold == 154 ? owners : OctaveFingeringEvidence.stackComponents(ink, width, height, l, t, r, b, gap, threshold);
            if (glyphs.size() != 2 || !OctaveFingeringEvidence.sameStack(owners, glyphs)) continue;
            var glyph = glyphs.get(row);
            if (!withinHarmonicStack(glyph, l, t, r, b, gap, x)) continue;
            if (OctaveFingeringEvidence.stackDigit(ink, width, height, l, t, r, b, glyph, gap, x, digit)) return true;
            if (digit != 1) continue;
            var reading = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                    glyph.left, glyph.top, glyph.right, glyph.bottom, () -> {});
            if (reading != null && reading.digit() == 1) return true;
        }
        return false;
    }

    static boolean repeatedThree(
            RawNumeralComponents.Component a, RawNumeralComponents.Component b, int sourceWidth) {
        var left = harmonicGlyphMask(a, sourceWidth);
        var right = harmonicGlyphMask(b, sourceWidth);
        for (int shift = -1; shift <= 1; shift++) {
            int matches = 0;
            for (int y = 0; y < 24; y++)
                for (int x = 0; x < 16; x++) {
                    int other = x + shift;
                    if (other >= 0 && other < 16 && left.get(y * 16 + x) && right.get(y * 16 + other))
                        matches++;
                }
            if (matches * 2 >= (left.cardinality() + right.cardinality()) * .89) return true;
        }
        return false;
    }

    private static BitSet harmonicGlyphMask(RawNumeralComponents.Component glyph, int sourceWidth) {
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        var source = new BitSet(w * h);
        for (int i = 0; i < glyph.size(); i++) {
            int pixel = glyph.pixel(i);
            source.set((pixel / sourceWidth - glyph.top) * w + pixel % sourceWidth - glyph.left);
        }
        var normalized = new BitSet(16 * 24);
        for (int y = 0; y < 24; y++)
            for (int x = 0; x < 16; x++)
                if (source.get((2 * y + 1) * h / 48 * w + (2 * x + 1) * w / 32))
                    normalized.set(y * 16 + x);
        return normalized;
    }
}
