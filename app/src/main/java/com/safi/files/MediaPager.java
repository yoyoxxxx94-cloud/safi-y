package com.safi.files;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.io.File;
import java.util.List;
import java.util.concurrent.Executor;

/** صور وفيديو تنسحب مع الإصبع: الحالية ومعها السابقة والتالية. في العربية التالية تدخل من الشمال. */
final class MediaPager extends FrameLayout {
    interface Listener {
        /** استقرت صفحة: اعرض اسمها وشغّلها إن كانت فيديو. */
        void settled(File file, FrameLayout page, Zoom image);
        /** بدأ السحب. */
        void leaving();
    }

    private static final class Page extends FrameLayout {
        final Zoom image;
        String path;

        Page(Context c) {
            super(c);
            image = new Zoom(c);
            addView(image, new FrameLayout.LayoutParams(-1, -1));
        }
    }

    private final List<String> files;
    private final Executor worker;
    private final Listener listener;
    private final LruCache<String, Drawable> ready = new LruCache<>(3);
    private Page before, now, after;   // السابقة في القائمة، والمعروضة، والتالية
    private int index;
    private float offset, downX, downY, startX;
    private boolean dragging, blocked, moving;
    private VelocityTracker speed;

    MediaPager(Context c, List<String> files, Executor worker, Listener listener) {
        super(c);
        this.files = files;
        this.worker = worker;
        this.listener = listener;
        setBackgroundColor(Color.BLACK);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        before = new Page(c);
        now = new Page(c);
        after = new Page(c);
        for (Page p : new Page[]{before, after, now}) addView(p, new FrameLayout.LayoutParams(-1, -1));
    }

    void show(int at) {
        index = at;
        offset = 0;
        bind(before, at - 1);
        bind(now, at);
        bind(after, at + 1);
        place();
        listener.settled(new File(now.path), now, now.image);
    }

    private void bind(Page page, int at) {
        String path = at >= 0 && at < files.size() ? files.get(at) : null;
        page.setVisibility(path == null ? View.INVISIBLE : View.VISIBLE);
        if (path != null && path.equals(page.path)) return;
        page.path = path;
        page.image.setVisibility(View.VISIBLE);
        page.image.setImageDrawable(null);
        if (path == null) return;
        Drawable kept = ready.get(path);
        if (kept != null) { set(page, kept); return; }
        worker.execute(() -> {
            Drawable d = load(new File(path));
            post(() -> {
                if (d != null) ready.put(path, d);
                if (path.equals(page.path)) set(page, d);
            });
        });
    }

    private void set(Page page, Drawable d) {
        page.image.zoomable = d != null && !Core.type(new File(page.path).getName()).equals("VID");
        page.image.setImageDrawable(d);
        if (d instanceof Animatable) ((Animatable) d).start();
    }

    /** الصورة بحجم مناسب للشاشة وباتجاهها الصحيح، أو أول لقطة من الفيديو. */
    private Drawable load(File f) {
        final int most = 2560;
        try {
            if (Core.type(f.getName()).equals("VID")) {
                MediaMetadataRetriever video = new MediaMetadataRetriever();
                try {
                    video.setDataSource(f.getPath());
                    Bitmap frame = video.getFrameAtTime(0);
                    return frame == null ? null : new BitmapDrawable(getResources(), frame);
                } finally { video.release(); }
            }
            if (Build.VERSION.SDK_INT >= 28)
                return ImageDecoder.decodeDrawable(ImageDecoder.createSource(f), (decoder, info, source) -> {
                    int big = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    if (big > most) decoder.setTargetSampleSize((big + most - 1) / most);
                });
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > most) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
            if (b == null) return null;
            int turn = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            int degrees = turn == 3 ? 180 : turn == 6 ? 90 : turn == 8 ? 270 : 0;
            if (degrees != 0) {
                Matrix m = new Matrix();
                m.postRotate(degrees);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            }
            return new BitmapDrawable(getResources(), b);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    private void place() {
        int w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        now.setTranslationX(offset);
        after.setTranslationX(offset - w);
        before.setTranslationX(offset + w);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { post(this::place); }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (moving) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX();
                downY = e.getRawY();
                dragging = false;
                blocked = now.image.zoomed() || files.size() < 2;   // المكبرة يحركها السحب ولا تنقلك
                if (speed != null) speed.recycle();
                speed = VelocityTracker.obtain();
                track(e);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                blocked = true;
                break;
            case MotionEvent.ACTION_MOVE:
                track(e);
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                if (!blocked && Math.abs(dx) > ViewConfiguration.get(getContext()).getScaledTouchSlop()
                        && Math.abs(dx) > Math.abs(dy)) {
                    dragging = true;
                    startX = e.getRawX();
                    listener.leaving();
                    return true;
                }
                break;
        }
        return false;
    }

    private void track(MotionEvent e) {
        if (speed == null) return;
        MotionEvent raw = MotionEvent.obtain(e);
        raw.setLocation(e.getRawX(), e.getRawY());
        speed.addMovement(raw);
        raw.recycle();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (moving) return true;
        if (!dragging) {
            onInterceptTouchEvent(e);   // لمسة لم يأخذها أحد
            return true;
        }
        track(e);
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            offset = e.getRawX() - startX;
            if (offset > 0 && index + 1 >= files.size() || offset < 0 && index == 0) offset /= 3;   // الطرف
            place();
        } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            speed.computeCurrentVelocity(1000);
            float v = speed.getXVelocity() / getResources().getDisplayMetrics().density;
            boolean cancelled = e.getActionMasked() == MotionEvent.ACTION_CANCEL;
            int step = 0;
            if (!cancelled && (offset > getWidth() / 2f || offset > 0 && v > 500) && index + 1 < files.size()) step = 1;
            if (!cancelled && (offset < -getWidth() / 2f || offset < 0 && v < -500) && index > 0) step = -1;
            glide(step);
        }
        return true;
    }

    private void glide(int step) {
        moving = true;
        ValueAnimator slide = ValueAnimator.ofFloat(offset, step * getWidth());
        slide.setDuration(220);
        slide.addUpdateListener(a -> {
            offset = (float) a.getAnimatedValue();
            place();
        });
        slide.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                moving = false;
                offset = 0;
                if (step != 0) turn(step);
                place();
                listener.settled(new File(now.path), now, now.image);
            }
        });
        slide.start();
    }

    /** الصفحة الظاهرة تبقى كما هي فلا وميض، وتُملأ البعيدة بالجديدة. */
    private void turn(int step) {
        now.image.reset();
        Page spare;
        if (step > 0) {
            spare = before;
            before = now;
            now = after;
            after = spare;
        } else {
            spare = after;
            after = now;
            now = before;
            before = spare;
        }
        index += step;
        bind(step > 0 ? after : before, index + step);
    }

    /** تكبير بإصبعين أو بضغطتين، وتحريك المكبرة. */
    static final class Zoom extends ImageView {
        boolean zoomable;
        private float scale = 1, moveX, moveY, lastX, lastY;
        private final ScaleGestureDetector pinch;
        private final GestureDetector taps;

        Zoom(Context c) {
            super(c);
            setScaleType(ScaleType.MATRIX);
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    to(scale * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                    return true;
                }
            });
            taps = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDoubleTap(MotionEvent e) {
                    to(zoomed() ? 1 : 2.5f, e.getX(), e.getY());
                    return true;
                }
            });
        }

        boolean zoomed() { return scale > 1.01f; }

        void reset() {
            scale = 1;
            moveX = moveY = 0;
            apply();
        }

        private void to(float wanted, float x, float y) {
            float next = Math.max(1, Math.min(6, wanted)), by = next / scale;
            float cx = x - getWidth() / 2f, cy = y - getHeight() / 2f;
            moveX = cx - (cx - moveX) * by;
            moveY = cy - (cy - moveY) * by;
            scale = next;
            apply();
        }

        private void apply() {
            Drawable d = getDrawable();
            if (d == null || getWidth() == 0 || d.getIntrinsicWidth() <= 0) return;
            float w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
            float fit = Math.min(getWidth() / w, getHeight() / h) * scale;
            float roomX = Math.max(0, (w * fit - getWidth()) / 2), roomY = Math.max(0, (h * fit - getHeight()) / 2);
            moveX = Math.max(-roomX, Math.min(roomX, moveX));
            moveY = Math.max(-roomY, Math.min(roomY, moveY));
            Matrix m = new Matrix();
            m.setScale(fit, fit);
            m.postTranslate((getWidth() - w * fit) / 2 + moveX, (getHeight() - h * fit) / 2 + moveY);
            setImageMatrix(m);
        }

        @Override public void setImageDrawable(Drawable d) {
            super.setImageDrawable(d);
            scale = 1;
            moveX = moveY = 0;
            apply();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { apply(); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!zoomable) return super.onTouchEvent(e);
            pinch.onTouchEvent(e);
            taps.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1
                    && !pinch.isInProgress() && zoomed()) {
                moveX += e.getX() - lastX;
                moveY += e.getY() - lastY;
                apply();
            }
            // متوسط الأصابع، حتى لا تقفز الصورة عند رفع أحدها
            int up = e.getActionMasked() == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
            float x = 0, y = 0;
            int n = 0;
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (i == up) continue;
                x += e.getX(i);
                y += e.getY(i);
                n++;
            }
            if (n > 0) { lastX = x / n; lastY = y / n; }
            return true;
        }
    }
}
