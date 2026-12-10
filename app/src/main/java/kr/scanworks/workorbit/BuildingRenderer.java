package kr.scanworks.workorbit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.io.InputStream;
import java.time.LocalDateTime;

/**
 * Draws the SCANWORKS building (design A, front isometric).
 * The building is a pre-rendered 3D image (assets/bld_cover.jpg, bld_open.jpg); the clock,
 * floor counts, red edges for blocked floors and today's briefing are drawn live on top.
 */
final class BuildingRenderer {

    private static final int CY = Color.rgb(95, 225, 255);
    private static final int RED = Color.rgb(255, 90, 74);
    private static final int TXT = Color.rgb(232, 242, 251);
    private static final int SUB = Color.rgb(143, 182, 200);
    private static final String[] WD = {"월", "화", "수", "목", "금", "토", "일"};
    private static final String[] FLOOR_NAMES = {"Media", "App Service", "Project Hub", "Advisory", "HQ"};

    /** Positions measured in the 3D scene, as fractions of the image (x, y). Floors bottom to top. */
    private static final class Geo {
        final String asset;
        final float[][] label;   // [floor][x,y]
        final float[][][] edge;  // [floor][left, front, right][x,y]
        final float[] tip;

        Geo(String asset, float[][] label, float[][][] edge, float[] tip) {
            this.asset = asset;
            this.label = label;
            this.edge = edge;
            this.tip = tip;
        }
    }

    private static final Geo COVER = new Geo("bld_cover.jpg",
            new float[][]{{.5f, .6233f}, {.5f, .5824f}, {.5f, .5415f}, {.5f, .5006f}, {.5f, .4598f}},
            new float[][][]{
                    {{.1625f, .5684f}, {.5f, .6399f}, {.8375f, .5684f}},
                    {{.1625f, .5276f}, {.5f, .599f}, {.8375f, .5276f}},
                    {{.1625f, .4867f}, {.5f, .5581f}, {.8375f, .4867f}},
                    {{.1625f, .4458f}, {.5f, .5172f}, {.8375f, .4458f}},
                    {{.1625f, .4049f}, {.5f, .4764f}, {.8375f, .4049f}}},
            new float[]{.6714f, .3042f});

    private static final Geo OPEN = new Geo("bld_open.jpg",
            new float[][]{{.675f, .7393f}, {.675f, .672f}, {.675f, .6048f}, {.675f, .5375f}, {.675f, .4703f}},
            new float[][][]{
                    {{.4158f, .656f}, {.675f, .7667f}, {.9342f, .656f}},
                    {{.4158f, .5887f}, {.675f, .6994f}, {.9342f, .5887f}},
                    {{.4158f, .5215f}, {.675f, .6322f}, {.9342f, .5215f}},
                    {{.4158f, .4542f}, {.675f, .5649f}, {.9342f, .4542f}},
                    {{.4158f, .387f}, {.675f, .4977f}, {.9342f, .387f}}},
            new float[]{.8067f, .2212f});

    private final Context ctx;
    private Bitmap bmp;
    private Geo geo;
    private Bitmap scaled;
    private int sw, sh;
    private float s, dx, dy;

    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    BuildingRenderer(Context ctx) {
        this.ctx = ctx;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeCap(Paint.Cap.ROUND);
        glow.setStrokeJoin(Paint.Join.ROUND);
    }

    void release() {
        if (scaled != null && scaled != bmp) scaled.recycle();
        if (bmp != null) bmp.recycle();
        scaled = null;
        bmp = null;
    }

    private void prepare(int w, int h) {
        Geo want = h > w * 1.6f ? COVER : OPEN;
        if (want != geo || bmp == null) {
            release();
            geo = want;
            try (InputStream in = ctx.getAssets().open(geo.asset)) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                bmp = BitmapFactory.decodeStream(in, null, o);
            } catch (Exception e) {
                bmp = null;
            }
            sw = sh = 0;
        }
        if (bmp == null || (sw == w && sh == h)) return;
        sw = w;
        sh = h;
        // fill the screen (center crop), scaled once so each frame is a plain copy
        s = Math.max(w / (float) bmp.getWidth(), h / (float) bmp.getHeight());
        int bw = Math.round(bmp.getWidth() * s), bh = Math.round(bmp.getHeight() * s);
        dx = (w - bw) / 2f;
        dy = (h - bh) / 2f;
        if (scaled != null && scaled != bmp) scaled.recycle();
        try {
            scaled = Bitmap.createScaledBitmap(bmp, bw, bh, true);
        } catch (Throwable t) {
            scaled = bmp;
        }
    }

    private float px(float fx) {
        return dx + fx * bmp.getWidth() * s;
    }

    private float py(float fy) {
        return dy + fy * bmp.getHeight() * s;
    }

    void draw(Canvas c, int w, int h, long nowMs, OrbitData data) {
        prepare(w, h);
        c.drawColor(Color.rgb(2, 5, 11));
        if (bmp == null) return;
        if (scaled == bmp) {
            c.save();
            c.translate(dx, dy);
            c.scale(s, s);
            c.drawBitmap(bmp, 0, 0, img);
            c.restore();
        } else {
            c.drawBitmap(scaled, dx, dy, img);
        }

        boolean tall = geo == COVER;
        float u = Math.min(w, h * 0.62f) / 100f;
        double t = nowMs / 1000.0;
        float pulse = (float) (0.5 + 0.5 * Math.sin(2 * Math.PI * t / 2.4));

        // antenna light
        float tx = px(geo.tip[0]), ty = py(geo.tip[1]);
        glow.setStyle(Paint.Style.FILL);
        glow.setMaskFilter(new BlurMaskFilter(2.2f * u, BlurMaskFilter.Blur.NORMAL));
        glow.setColor(withAlpha(RED, (int) (90 + 140 * pulse)));
        c.drawCircle(tx, ty, (1.2f + .8f * pulse) * u, glow);
        glow.setMaskFilter(null);
        glow.setStyle(Paint.Style.STROKE);

        // floors: red neon edge when blocked, then the label box
        int n = Math.min(5, geo.label.length);
        for (int i = 0; i < n; i++) {
            OrbitData.Floor f = floor(data, i);
            if (f != null && f.blocked > 0) {
                float[][] e = geo.edge[i];
                path.reset();
                path.moveTo(px(e[0][0]), py(e[0][1]));
                path.lineTo(px(e[1][0]), py(e[1][1]));
                path.lineTo(px(e[2][0]), py(e[2][1]));
                glow.setStrokeWidth(1.6f * u);
                glow.setMaskFilter(new BlurMaskFilter(1.6f * u, BlurMaskFilter.Blur.NORMAL));
                glow.setColor(withAlpha(RED, (int) (110 + 110 * pulse)));
                c.drawPath(path, glow);
                glow.setMaskFilter(null);
                line.setStrokeWidth(.45f * u);
                line.setColor(Color.rgb(255, 150, 130));
                c.drawPath(path, line);
            }
        }
        for (int i = 0; i < n; i++) {
            drawLabel(c, w, u, i, floor(data, i));
        }

        // clock and date line
        LocalDateTime now = LocalDateTime.now();
        float left = (tall ? 6f : 6.5f) * u;
        float top = (tall ? 15f : 12f) * u;
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(15f * u);
        text.setColor(TXT);
        text.setShadowLayer(2.5f * u, 0, 0, withAlpha(CY, 110));
        c.drawText(String.format("%02d:%02d", now.getHour(), now.getMinute()), left, top, text);
        text.setShadowLayer(0, 0, 0, 0);
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(3.3f * u);
        text.setColor(SUB);
        StringBuilder sb = new StringBuilder();
        sb.append(now.getMonthValue()).append("월 ").append(now.getDayOfMonth()).append("일 ")
                .append(WD[now.getDayOfWeek().getValue() - 1]).append("요일");
        if (data.openTotal >= 0) sb.append(" · 진행 ").append(data.openTotal);
        if (data.blockedTotal > 0) sb.append(" · 막힘 ").append(data.blockedTotal);
        c.drawText(sb.toString(), left, top + 6f * u, text);

        drawBriefing(c, w, h, u, tall, data);
    }

    private OrbitData.Floor floor(OrbitData data, int i) {
        String key = (i + 1) + "F";
        for (OrbitData.Floor f : data.floors) {
            if (key.equalsIgnoreCase(f.f)) return f;
        }
        return null;
    }

    private void drawLabel(Canvas c, int w, float u, int i, OrbitData.Floor f) {
        boolean red = f != null && f.blocked > 0;
        String name = f != null && !f.name.isEmpty() ? f.name : FLOOR_NAMES[i];
        String fl = (i + 1) + "F";
        String cnt = f != null ? String.valueOf(f.open) : "";
        String sub = red ? "막힘 " + f.blocked + " · " + name : name;

        text.setTypeface(Typeface.DEFAULT);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(2.1f * u);
        float subW = text.measureText(sub);
        text.setTextSize(3.4f * u);
        float headW = text.measureText(fl + "  " + cnt);
        float bw = Math.max(18f * u, Math.max(subW, headW) + 3.2f * u);
        float bh = 8.6f * u;
        float x = Math.min(px(geo.label[i][0]) + 3f * u, w - bw - 2f * u);
        float y = py(geo.label[i][1]) - 4f * u;
        rect.set(x, y, x + bw, y + bh);

        box.setStyle(Paint.Style.FILL);
        box.setColor(Color.argb(200, 4, 12, 22));
        c.drawRoundRect(rect, .6f * u, .6f * u, box);
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(Math.max(1f, .25f * u));
        box.setColor(red ? RED : CY);
        c.drawRoundRect(rect, .6f * u, .6f * u, box);

        float tx = x + 1.6f * u;
        text.setTextSize(3.4f * u);
        text.setColor(Color.WHITE);
        c.drawText(fl, tx, y + 4.1f * u, text);
        if (!cnt.isEmpty()) {
            text.setColor(red ? Color.rgb(255, 138, 122) : Color.rgb(159, 233, 255));
            c.drawText(cnt, tx + text.measureText(fl + " "), y + 4.1f * u, text);
        }
        text.setTextSize(2.1f * u);
        text.setColor(red ? Color.rgb(255, 122, 106) : SUB);
        c.drawText(sub, tx, y + 7.1f * u, text);
    }

    private void drawBriefing(Canvas c, int w, int h, float u, boolean tall, OrbitData data) {
        int nb = Math.min(3, data.briefing.size());
        if (nb == 0) return;
        float lh = 4.2f * u;
        float left = (tall ? 6f : 6.5f) * u;
        float colW = tall ? w - 2 * left : Math.min(w * 0.5f, 60f * u);
        // above the lock-screen shortcuts on the cover screen
        float bottom = tall ? h * 0.88f : h * 0.93f;
        float y = bottom - nb * lh - 5f * u;

        text.setTypeface(Typeface.DEFAULT);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(2.9f * u);
        text.setColor(CY);
        c.drawText("오늘의 브리핑", left, y, text);
        y += 5f * u;
        text.setTextSize(2.7f * u);
        for (int i = 0; i < nb; i++) {
            String s = data.briefing.get(i);
            boolean bad = s.startsWith("막힘") && !s.startsWith("막힌");
            int dot = s.indexOf(" · ");
            if (bad && dot > 0) {
                text.setColor(RED);
                String head = s.substring(0, dot);
                c.drawText(head, left, y, text);
                float hw = text.measureText(head);
                text.setColor(TXT);
                c.drawText(fit(s.substring(dot), colW - hw), left + hw, y, text);
            } else {
                text.setColor(TXT);
                c.drawText(fit(s, colW), left, y, text);
            }
            y += lh;
        }
    }

    private String fit(String s, float max) {
        if (s == null) return "";
        if (text.measureText(s) <= max) return s;
        float room = max - text.measureText("…");
        if (room <= 0) return "";
        int k = text.breakText(s, true, room, null);
        return s.substring(0, Math.max(0, k)) + "…";
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)),
                Color.red(color), Color.green(color), Color.blue(color));
    }
}
