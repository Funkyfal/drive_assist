package com.geely.assist.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Resolution-independent minimalist vector icons drawn via Canvas/Path.
 * Stroke thickness automatically follows {@link AppTheme#iconStrokePx(Context, float)}.
 */
final class VectorIcons {
    enum Icon {
        FAN,
        AC,
        FRONT_DEFROST,
        REAR_DEFROST,
        FRONT_HEAT,
        WHEEL_HEAT,
        CARPLAY,
        LOCK_CLOSED,
        LOCK_OPEN,
        SETTINGS,
        HOME,
        WIDGETS,
        PALETTE,
        SYSTEM,
        BATTERY,
        SPEED,
        CLOCK,
        SEAT_HEAT,
        QUICK,
        DRIVE_ECO,
        DRIVE_COMFORT,
        DRIVE_SPORT,
        REGEN,
        AIR_FACE,
        AIR_FEET,
        AIR_FACE_FEET,
        AIR_GLASS,
        AIR_GLASS_FEET,
        SOUND,
        MIC,
        TRUNK_FRONT,
        TRUNK_REAR,
        MUSIC,
        MEDIA_PREV,
        MEDIA_PLAY,
        MEDIA_PAUSE,
        MEDIA_NEXT,
        APPS,
        AUDIO_SOURCE,
        TRIP,
        CAMERA,
        WIPER
    }

    private VectorIcons() { }

    static final class IconView extends View {
        private Icon icon;
        private int tint;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        IconView(Context ctx, Icon icon, int tint) {
            super(ctx);
            this.icon = icon;
            this.tint = tint;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            fillPaint.setStyle(Paint.Style.FILL);
        }

        void setIcon(Icon icon) {
            if (this.icon != icon) {
                this.icon = icon;
                invalidate();
            }
        }

        void setTint(int color) {
            if (this.tint != color) {
                this.tint = color;
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0 || icon == null) return;

            float s = Math.min(w, h);
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = s * 0.40f;

            // Scale base stroke proportionally to icon size + user weight preference
            float baseDp = Math.max(1.8f, s / (getResources().getDisplayMetrics().density * 18f));
            float stroke = AppTheme.iconStrokePx(getContext(), baseDp);
            paint.setStrokeWidth(stroke);
            paint.setColor(tint);
            fillPaint.setColor(tint);

            switch (icon) {
                case FAN:
                    drawFan(c, cx, cy, r);
                    break;
                case AC:
                    drawSnowflake(c, cx, cy, r);
                    break;
                case FRONT_DEFROST:
                    drawFrontDefrost(c, cx, cy, r);
                    break;
                case REAR_DEFROST:
                    drawRearDefrost(c, cx, cy, r);
                    break;
                case FRONT_HEAT:
                    drawFrontHeat(c, cx, cy, r);
                    break;
                case WHEEL_HEAT:
                    drawWheelHeat(c, cx, cy, r);
                    break;
                case CARPLAY:
                    drawCarPlay(c, cx, cy, r);
                    break;
                case LOCK_CLOSED:
                    drawLock(c, cx, cy, r, false);
                    break;
                case LOCK_OPEN:
                    drawLock(c, cx, cy, r, true);
                    break;
                case SETTINGS:
                    drawGear(c, cx, cy, r);
                    break;
                case HOME:
                    drawHome(c, cx, cy, r);
                    break;
                case WIDGETS:
                    drawWidgetsGrid(c, cx, cy, r);
                    break;
                case PALETTE:
                    drawSun(c, cx, cy, r);
                    break;
                case SYSTEM:
                    drawSliders(c, cx, cy, r);
                    break;
                case BATTERY:
                    drawBattery(c, cx, cy, r);
                    break;
                case SPEED:
                    drawSpeedometer(c, cx, cy, r);
                    break;
                case CLOCK:
                    drawClock(c, cx, cy, r);
                    break;
                case SEAT_HEAT:
                    drawSeatHeat(c, cx, cy, r);
                    break;
                case QUICK:
                    drawQuickBolt(c, cx, cy, r);
                    break;
                case DRIVE_ECO:
                    drawDriveEco(c, cx, cy, r);
                    break;
                case DRIVE_COMFORT:
                    drawDriveComfort(c, cx, cy, r);
                    break;
                case DRIVE_SPORT:
                    drawDriveSport(c, cx, cy, r);
                    break;
                case REGEN:
                    drawRegen(c, cx, cy, r);
                    break;
                case AIR_FACE:
                    drawAirflowPerson(c, cx, cy, r, true, false, false);
                    break;
                case AIR_FEET:
                    drawAirflowPerson(c, cx, cy, r, false, true, false);
                    break;
                case AIR_FACE_FEET:
                    drawAirflowPerson(c, cx, cy, r, true, true, false);
                    break;
                case AIR_GLASS:
                    drawAirflowPerson(c, cx, cy, r, false, false, true);
                    break;
                case AIR_GLASS_FEET:
                    drawAirflowPerson(c, cx, cy, r, false, true, true);
                    break;
                case SOUND:
                    drawSoundSpeaker(c, cx, cy, r);
                    break;
                case MIC:
                    drawMic(c, cx, cy, r);
                    break;
                case TRUNK_FRONT:
                    drawTrunk(c, cx, cy, r, true);
                    break;
                case TRUNK_REAR:
                    drawTrunk(c, cx, cy, r, false);
                    break;
                case MUSIC:
                    drawMusicNote(c, cx, cy, r);
                    break;
                case MEDIA_PREV:
                    drawMediaSkip(c, cx, cy, r, false);
                    break;
                case MEDIA_NEXT:
                    drawMediaSkip(c, cx, cy, r, true);
                    break;
                case MEDIA_PLAY:
                    drawMediaPlay(c, cx, cy, r);
                    break;
                case MEDIA_PAUSE:
                    drawMediaPause(c, cx, cy, r);
                    break;
                case APPS:
                    drawAppsGrid(c, cx, cy, r);
                    break;
                case AUDIO_SOURCE:
                    drawAudioSource(c, cx, cy, r);
                    break;
                case TRIP:
                    drawTripRoad(c, cx, cy, r);
                    break;
                case CAMERA:
                    drawCamera(c, cx, cy, r);
                    break;
                case WIPER:
                    drawWiper(c, cx, cy, r);
                    break;
            }
        }

        private void drawFan(Canvas c, float cx, float cy, float r) {
            c.drawCircle(cx, cy, r * 0.17f, paint);
            for (int i = 0; i < 4; i++) {
                c.save();
                c.rotate(i * 90f, cx, cy);
                path.reset();
                path.moveTo(cx, cy - r * 0.18f);
                path.cubicTo(cx - r * 0.34f, cy - r * 0.45f,
                        cx - r * 0.12f, cy - r * 0.98f,
                        cx + r * 0.22f, cy - r * 0.88f);
                path.cubicTo(cx + r * 0.44f, cy - r * 0.78f,
                        cx + r * 0.28f, cy - r * 0.34f,
                        cx + r * 0.12f, cy - r * 0.16f);
                c.drawPath(path, paint);
                c.restore();
            }
        }

        private void drawSnowflake(Canvas c, float cx, float cy, float r) {
            for (int i = 0; i < 6; i++) {
                c.save();
                c.rotate(i * 60f, cx, cy);
                c.drawLine(cx, cy, cx, cy - r, paint);
                // Small chevron branch near tip
                float by = cy - r * 0.62f;
                c.drawLine(cx, by, cx - r * 0.22f, by - r * 0.18f, paint);
                c.drawLine(cx, by, cx + r * 0.22f, by - r * 0.18f, paint);
                c.restore();
            }
        }

        private void drawWindshieldOutline(Canvas c, float cx, float cy, float r) {
            path.reset();
            // Curved windshield trapezoid
            path.moveTo(cx - r * 0.72f, cy - r * 0.56f);
            path.quadTo(cx, cy - r * 0.78f, cx + r * 0.72f, cy - r * 0.56f);
            path.lineTo(cx + r * 0.96f, cy + r * 0.46f);
            path.quadTo(cx, cy + r * 0.28f, cx - r * 0.96f, cy + r * 0.46f);
            path.close();
            c.drawPath(path, paint);
        }

        private void drawWaveArrows(Canvas c, float cx, float cy, float r, boolean withHeads) {
            for (int i = -1; i <= 1; i++) {
                float x = cx + i * r * 0.38f;
                float top = cy - r * 0.26f;
                float bot = cy + r * 0.78f;
                path.reset();
                path.moveTo(x, bot);
                path.cubicTo(x - r * 0.14f, bot - r * 0.34f,
                        x + r * 0.14f, top + r * 0.34f,
                        x, top);
                c.drawPath(path, paint);
                if (withHeads) {
                    c.drawLine(x, top, x - r * 0.11f, top + r * 0.14f, paint);
                    c.drawLine(x, top, x + r * 0.11f, top + r * 0.14f, paint);
                }
            }
        }

        private void drawFrontDefrost(Canvas c, float cx, float cy, float r) {
            drawWindshieldOutline(c, cx, cy - r * 0.05f, r);
            drawWaveArrows(c, cx, cy, r, true);
        }

        private void drawRearDefrost(Canvas c, float cx, float cy, float r) {
            rect.set(cx - r * 0.88f, cy - r * 0.52f, cx + r * 0.88f, cy + r * 0.42f);
            c.drawRoundRect(rect, r * 0.16f, r * 0.16f, paint);
            drawWaveArrows(c, cx, cy, r, true);
        }

        private void drawFrontHeat(Canvas c, float cx, float cy, float r) {
            drawWindshieldOutline(c, cx, cy - r * 0.04f, r);
            // Vertical electric heating filaments inside glass
            for (int i = -1; i <= 1; i++) {
                float x = cx + i * r * 0.34f;
                path.reset();
                path.moveTo(x, cy - r * 0.40f);
                path.lineTo(x + r * 0.07f, cy - r * 0.18f);
                path.lineTo(x - r * 0.07f, cy + r * 0.04f);
                path.lineTo(x + r * 0.07f, cy + r * 0.24f);
                c.drawPath(path, paint);
            }
        }

        private void drawWheelHeat(Canvas c, float cx, float cy, float r) {
            float wy = cy + r * 0.12f;
            float wr = r * 0.72f;
            c.drawCircle(cx, wy, wr, paint);
            c.drawCircle(cx, wy, wr * 0.24f, paint);
            // 3 spokes
            c.drawLine(cx - wr * 0.96f, wy - wr * 0.08f, cx - wr * 0.24f, wy, paint);
            c.drawLine(cx + wr * 0.24f, wy, cx + wr * 0.96f, wy - wr * 0.08f, paint);
            c.drawLine(cx, wy + wr * 0.24f, cx, wy + wr * 0.96f, paint);
            // Heat waves on top
            for (int i = -1; i <= 1; i++) {
                float x = cx + i * r * 0.32f;
                float top = cy - r * 0.92f;
                float bot = cy - r * 0.54f;
                path.reset();
                path.moveTo(x, bot);
                path.quadTo(x - r * 0.09f, (top + bot) * 0.5f, x, top);
                c.drawPath(path, paint);
            }
        }

        private void drawCarPlay(Canvas c, float cx, float cy, float r) {
            // Rounded screen frame + play triangle + dock bar
            rect.set(cx - r * 0.88f, cy - r * 0.72f, cx + r * 0.88f, cy + r * 0.72f);
            c.drawRoundRect(rect, r * 0.28f, r * 0.28f, paint);
            // Left dock divider line
            c.drawLine(cx - r * 0.44f, cy - r * 0.70f, cx - r * 0.44f, cy + r * 0.70f, paint);
            // Play triangle on the right
            path.reset();
            path.moveTo(cx - r * 0.06f, cy - r * 0.34f);
            path.lineTo(cx + r * 0.48f, cy);
            path.lineTo(cx - r * 0.06f, cy + r * 0.34f);
            path.close();
            c.drawPath(path, paint);
        }

        private void drawLock(Canvas c, float cx, float cy, float r, boolean open) {
            // Lock body
            rect.set(cx - r * 0.62f, cy - r * 0.06f, cx + r * 0.62f, cy + r * 0.78f);
            c.drawRoundRect(rect, r * 0.18f, r * 0.18f, paint);
            // Shackle
            path.reset();
            if (open) {
                path.moveTo(cx - r * 0.36f, cy - r * 0.06f);
                path.lineTo(cx - r * 0.36f, cy - r * 0.46f);
                rect.set(cx - r * 0.36f, cy - r * 0.84f, cx + r * 0.36f, cy - r * 0.12f);
                path.arcTo(rect, 180f, 150f, false);
            } else {
                path.moveTo(cx - r * 0.36f, cy - r * 0.06f);
                path.lineTo(cx - r * 0.36f, cy - r * 0.42f);
                rect.set(cx - r * 0.36f, cy - r * 0.78f, cx + r * 0.36f, cy - r * 0.06f);
                path.arcTo(rect, 180f, 180f, false);
                path.lineTo(cx + r * 0.36f, cy - r * 0.06f);
            }
            c.drawPath(path, paint);
            // Keyhole dot
            c.drawCircle(cx, cy + r * 0.36f, Math.max(paint.getStrokeWidth() * 0.65f, r * 0.10f), fillPaint);
        }

        private void drawGear(Canvas c, float cx, float cy, float r) {
            c.drawCircle(cx, cy, r * 0.30f, paint);
            c.drawCircle(cx, cy, r * 0.68f, paint);
            for (int i = 0; i < 8; i++) {
                c.save();
                c.rotate(i * 45f, cx, cy);
                c.drawLine(cx, cy - r * 0.72f, cx, cy - r * 0.98f, paint);
                c.restore();
            }
        }

        private void drawHome(Canvas c, float cx, float cy, float r) {
            // Roof
            path.reset();
            path.moveTo(cx - r * 0.88f, cy - r * 0.04f);
            path.lineTo(cx, cy - r * 0.84f);
            path.lineTo(cx + r * 0.88f, cy - r * 0.04f);
            c.drawPath(path, paint);
            // Walls + open bottom doorway
            path.reset();
            path.moveTo(cx - r * 0.62f, cy - r * 0.24f);
            path.lineTo(cx - r * 0.62f, cy + r * 0.78f);
            path.lineTo(cx + r * 0.62f, cy + r * 0.78f);
            path.lineTo(cx + r * 0.62f, cy - r * 0.24f);
            c.drawPath(path, paint);
        }

        private void drawWidgetsGrid(Canvas c, float cx, float cy, float r) {
            float g = r * 0.16f;
            float sz = r * 0.68f;
            float cr = r * 0.18f;
            rect.set(cx - g - sz, cy - g - sz, cx - g, cy - g);
            c.drawRoundRect(rect, cr, cr, paint);
            rect.set(cx + g, cy - g - sz, cx + g + sz, cy - g);
            c.drawRoundRect(rect, cr, cr, paint);
            rect.set(cx - g - sz, cy + g, cx - g, cy + g + sz);
            c.drawRoundRect(rect, cr, cr, paint);
            rect.set(cx + g, cy + g, cx + g + sz, cy + g + sz);
            c.drawRoundRect(rect, cr, cr, paint);
        }

        private void drawSun(Canvas c, float cx, float cy, float r) {
            c.drawCircle(cx, cy, r * 0.42f, paint);
            for (int i = 0; i < 8; i++) {
                c.save();
                c.rotate(i * 45f, cx, cy);
                c.drawLine(cx, cy - r * 0.68f, cx, cy - r * 0.96f, paint);
                c.restore();
            }
        }

        private void drawSliders(Canvas c, float cx, float cy, float r) {
            float[] ys = { cy - r * 0.56f, cy, cy + r * 0.56f };
            float[] kx = { cx - r * 0.25f, cx + r * 0.30f, cx - r * 0.10f };
            for (int i = 0; i < 3; i++) {
                c.drawLine(cx - r * 0.85f, ys[i], cx + r * 0.85f, ys[i], paint);
                c.drawCircle(kx[i], ys[i], r * 0.18f, fillPaint);
            }
        }

        private void drawBattery(Canvas c, float cx, float cy, float r) {
            rect.set(cx - r * 0.88f, cy - r * 0.48f, cx + r * 0.72f, cy + r * 0.48f);
            c.drawRoundRect(rect, r * 0.18f, r * 0.18f, paint);
            c.drawLine(cx + r * 0.90f, cy - r * 0.20f, cx + r * 0.90f, cy + r * 0.20f, paint);
            // Lightning bolt inside
            path.reset();
            path.moveTo(cx + r * 0.04f, cy - r * 0.28f);
            path.lineTo(cx - r * 0.22f, cy + r * 0.04f);
            path.lineTo(cx - r * 0.02f, cy + r * 0.04f);
            path.lineTo(cx - r * 0.14f, cy + r * 0.30f);
            path.lineTo(cx + r * 0.16f, cy - r * 0.04f);
            path.lineTo(cx - r * 0.04f, cy - r * 0.04f);
            c.drawPath(path, paint);
        }

        private void drawSpeedometer(Canvas c, float cx, float cy, float r) {
            rect.set(cx - r * 0.88f, cy - r * 0.76f, cx + r * 0.88f, cy + r * 1.00f);
            c.drawArc(rect, 195f, 150f, false, paint);
            c.drawCircle(cx, cy + r * 0.22f, r * 0.14f, fillPaint);
            c.drawLine(cx, cy + r * 0.22f, cx + r * 0.48f, cy - r * 0.32f, paint);
        }

        private void drawClock(Canvas c, float cx, float cy, float r) {
            c.drawCircle(cx, cy, r * 0.84f, paint);
            c.drawLine(cx, cy, cx, cy - r * 0.46f, paint);
            c.drawLine(cx, cy, cx + r * 0.36f, cy + r * 0.16f, paint);
        }

        private void drawSeatHeat(Canvas c, float cx, float cy, float r) {
            // Simple seat profile + 2 heat waves
            path.reset();
            path.moveTo(cx - r * 0.36f, cy - r * 0.74f);
            path.lineTo(cx - r * 0.10f, cy + r * 0.26f);
            path.lineTo(cx + r * 0.64f, cy + r * 0.26f);
            c.drawPath(path, paint);
            // Heat waves under seat
            for (int i = 0; i < 2; i++) {
                float x = cx - r * 0.02f + i * r * 0.34f;
                path.reset();
                path.moveTo(x, cy + r * 0.84f);
                path.quadTo(x - r * 0.10f, cy + r * 0.66f, x, cy + r * 0.48f);
                c.drawPath(path, paint);
            }
        }

        private void drawQuickBolt(Canvas c, float cx, float cy, float r) {
            path.reset();
            path.moveTo(cx + r * 0.14f, cy - r * 0.86f);
            path.lineTo(cx - r * 0.56f, cy + r * 0.08f);
            path.lineTo(cx - r * 0.02f, cy + r * 0.08f);
            path.lineTo(cx - r * 0.20f, cy + r * 0.86f);
            path.lineTo(cx + r * 0.56f, cy - r * 0.10f);
            path.lineTo(cx + r * 0.02f, cy - r * 0.10f);
            path.close();
            c.drawPath(path, paint);
        }

        private void drawDriveEco(Canvas c, float cx, float cy, float r) {
            // Minimalist leaf with stem & vein (ECO mode)
            path.reset();
            path.moveTo(cx - r * 0.62f, cy + r * 0.62f);
            path.cubicTo(cx - r * 0.72f, cy - r * 0.36f, cx + r * 0.05f, cy - r * 0.82f, cx + r * 0.74f, cy - r * 0.74f);
            path.cubicTo(cx + r * 0.72f, cy + r * 0.10f, cx + r * 0.24f, cy + r * 0.68f, cx - r * 0.62f, cy + r * 0.62f);
            c.drawPath(path, paint);
            // Stem + vein
            path.reset();
            path.moveTo(cx - r * 0.78f, cy + r * 0.78f);
            path.quadTo(cx - r * 0.12f, cy + r * 0.12f, cx + r * 0.42f, cy - r * 0.38f);
            c.drawPath(path, paint);
        }

        private void drawDriveComfort(Canvas c, float cx, float cy, float r) {
            // Sleek side car silhouette (Comfort mode)
            path.reset();
            path.moveTo(cx - r * 0.86f, cy + r * 0.28f);
            path.lineTo(cx - r * 0.86f, cy + r * 0.02f);
            path.lineTo(cx - r * 0.54f, cy - r * 0.10f);
            path.lineTo(cx - r * 0.26f, cy - r * 0.46f);
            path.lineTo(cx + r * 0.36f, cy - r * 0.46f);
            path.lineTo(cx + r * 0.62f, cy - r * 0.08f);
            path.lineTo(cx + r * 0.86f, cy + r * 0.04f);
            path.lineTo(cx + r * 0.86f, cy + r * 0.28f);
            c.drawPath(path, paint);
            // Undercarriage line between wheels
            c.drawLine(cx - r * 0.26f, cy + r * 0.28f, cx + r * 0.26f, cy + r * 0.28f, paint);
            // Wheels
            c.drawCircle(cx - r * 0.48f, cy + r * 0.32f, r * 0.20f, paint);
            c.drawCircle(cx + r * 0.48f, cy + r * 0.32f, r * 0.20f, paint);
        }

        private void drawDriveSport(Canvas c, float cx, float cy, float r) {
            // Racing checkered flag on angled pole (Sport mode)
            c.drawLine(cx - r * 0.56f, cy + r * 0.80f, cx - r * 0.32f, cy - r * 0.78f, paint);
            // Waving flag outline
            path.reset();
            path.moveTo(cx - r * 0.32f, cy - r * 0.72f);
            path.quadTo(cx + r * 0.10f, cy - r * 0.90f, cx + r * 0.40f, cy - r * 0.66f);
            path.quadTo(cx + r * 0.64f, cy - r * 0.50f, cx + r * 0.80f, cy - r * 0.62f);
            path.lineTo(cx + r * 0.64f, cy + r * 0.16f);
            path.quadTo(cx + r * 0.44f, cy + r * 0.28f, cx + r * 0.22f, cy + r * 0.12f);
            path.quadTo(cx - r * 0.06f, cy - r * 0.06f, cx - r * 0.44f, cy + r * 0.06f);
            c.drawPath(path, paint);
            // Inner checker accents
            c.drawLine(cx + r * 0.12f, cy - r * 0.74f, cx + r * 0.00f, cy + r * 0.04f, paint);
            c.drawLine(cx - r * 0.38f, cy - r * 0.32f, cx + r * 0.72f, cy - r * 0.24f, paint);
        }

        private void drawRegen(Canvas c, float cx, float cy, float r) {
            // Circular energy-recovery arcs + arrowheads around a lightning bolt
            rect.set(cx - r * 0.82f, cy - r * 0.82f, cx + r * 0.82f, cy + r * 0.82f);
            c.drawArc(rect, -60f, 130f, false, paint);
            c.drawArc(rect, 120f, 130f, false, paint);
            // Top-left arrowhead
            c.drawLine(cx - r * 0.32f, cy - r * 0.76f, cx - r * 0.62f, cy - r * 0.68f, paint);
            c.drawLine(cx - r * 0.32f, cy - r * 0.76f, cx - r * 0.44f, cy - r * 0.48f, paint);
            // Bottom-right arrowhead
            c.drawLine(cx + r * 0.32f, cy + r * 0.76f, cx + r * 0.62f, cy + r * 0.68f, paint);
            c.drawLine(cx + r * 0.32f, cy + r * 0.76f, cx + r * 0.44f, cy + r * 0.48f, paint);
            // Center lightning bolt
            path.reset();
            path.moveTo(cx + r * 0.08f, cy - r * 0.44f);
            path.lineTo(cx - r * 0.26f, cy + r * 0.04f);
            path.lineTo(cx - r * 0.02f, cy + r * 0.04f);
            path.lineTo(cx - r * 0.12f, cy + r * 0.44f);
            path.lineTo(cx + r * 0.26f, cy - r * 0.04f);
            path.lineTo(cx + r * 0.02f, cy - r * 0.04f);
            path.close();
            c.drawPath(path, paint);
        }

        private void drawAirflowPerson(Canvas c, float cx, float cy, float r,
                                       boolean face, boolean feet, boolean glass) {
            // Seated driver silhouette on the right half (facing left toward dash)
            // Head
            c.drawCircle(cx + r * 0.34f, cy - r * 0.48f, r * 0.19f, paint);
            // Torso + thigh + lower leg (clean continuous automotive posture)
            path.reset();
            path.moveTo(cx + r * 0.42f, cy - r * 0.16f);
            path.lineTo(cx + r * 0.24f, cy + r * 0.36f);
            path.lineTo(cx - r * 0.16f, cy + r * 0.36f);
            path.lineTo(cx - r * 0.28f, cy + r * 0.78f);
            c.drawPath(path, paint);
            // Seat backrest subtle accent behind person
            path.reset();
            path.moveTo(cx + r * 0.74f, cy - r * 0.16f);
            path.lineTo(cx + r * 0.56f, cy + r * 0.58f);
            path.lineTo(cx + r * 0.14f, cy + r * 0.58f);
            c.drawPath(path, paint);

            // Windshield upward arrow (top-left)
            if (glass) {
                float sx = cx - r * 0.72f, sy = cy - r * 0.34f;
                float ex = cx - r * 0.26f, ey = cy - r * 0.78f;
                c.drawLine(sx, sy, ex, ey, paint);
                c.drawLine(ex, ey, ex - r * 0.24f, ey + r * 0.04f, paint);
                c.drawLine(ex, ey, ex - r * 0.04f, ey + r * 0.24f, paint);
            }
            // Face horizontal arrow (middle-left -> right toward face)
            if (face) {
                float sx = cx - r * 0.78f, y = cy - r * 0.14f;
                float ex = cx - r * 0.14f;
                c.drawLine(sx, y, ex, y, paint);
                c.drawLine(ex, y, ex - r * 0.18f, y - r * 0.16f, paint);
                c.drawLine(ex, y, ex - r * 0.18f, y + r * 0.16f, paint);
            }
            // Feet downward-right arrow (lower-left -> feet)
            if (feet) {
                float sx = cx - r * 0.78f, sy = cy + r * 0.24f;
                float ex = cx - r * 0.44f, ey = cy + r * 0.68f;
                c.drawLine(sx, sy, ex, ey, paint);
                c.drawLine(ex, ey, ex - r * 0.22f, ey - r * 0.04f, paint);
                c.drawLine(ex, ey, ex - r * 0.02f, ey - r * 0.22f, paint);
            }
        }

        private void drawSoundSpeaker(Canvas c, float cx, float cy, float r) {
            // Speaker cone on left
            path.reset();
            path.moveTo(cx - r * 0.76f, cy - r * 0.28f);
            path.lineTo(cx - r * 0.40f, cy - r * 0.28f);
            path.lineTo(cx + r * 0.02f, cy - r * 0.68f);
            path.lineTo(cx + r * 0.02f, cy + r * 0.68f);
            path.lineTo(cx - r * 0.40f, cy + r * 0.28f);
            path.lineTo(cx - r * 0.76f, cy + r * 0.28f);
            path.close();
            c.drawPath(path, paint);
            // Two sound waves on right
            rect.set(cx - r * 0.14f, cy - r * 0.38f, cx + r * 0.46f, cy + r * 0.38f);
            c.drawArc(rect, -48f, 96f, false, paint);
            rect.set(cx - r * 0.10f, cy - r * 0.68f, cx + r * 0.80f, cy + r * 0.68f);
            c.drawArc(rect, -48f, 96f, false, paint);
        }

        private void drawMic(Canvas c, float cx, float cy, float r) {
            // Capsule body
            rect.set(cx - r * 0.28f, cy - r * 0.78f, cx + r * 0.28f, cy + r * 0.10f);
            c.drawRoundRect(rect, r * 0.28f, r * 0.28f, paint);
            // U-cradle arc
            rect.set(cx - r * 0.56f, cy - r * 0.42f, cx + r * 0.56f, cy + r * 0.42f);
            c.drawArc(rect, 0f, 180f, false, paint);
            // Stand + base
            c.drawLine(cx, cy + r * 0.42f, cx, cy + r * 0.78f, paint);
            c.drawLine(cx - r * 0.34f, cy + r * 0.78f, cx + r * 0.34f, cy + r * 0.78f, paint);
        }

        private void drawTrunk(Canvas c, float cx, float cy, float r, boolean front) {
            // Minimalist side car silhouette with open front hood (left) or open rear tailgate (right)
            if (front) {
                // Open hood raised on left
                c.drawLine(cx - r * 0.84f, cy - r * 0.42f, cx - r * 0.42f, cy - r * 0.06f, paint);
                // Windshield -> roof -> rear -> bumper
                path.reset();
                path.moveTo(cx - r * 0.42f, cy - r * 0.06f);
                path.lineTo(cx - r * 0.14f, cy - r * 0.44f);
                path.lineTo(cx + r * 0.44f, cy - r * 0.44f);
                path.lineTo(cx + r * 0.80f, cy + r * 0.02f);
                path.lineTo(cx + r * 0.86f, cy + r * 0.32f);
                c.drawPath(path, paint);
                // Front lower bumper
                c.drawLine(cx - r * 0.84f, cy + r * 0.04f, cx - r * 0.84f, cy + r * 0.32f, paint);
            } else {
                // Front bumper -> hood -> windshield -> roof
                path.reset();
                path.moveTo(cx - r * 0.86f, cy + r * 0.32f);
                path.lineTo(cx - r * 0.84f, cy + r * 0.02f);
                path.lineTo(cx - r * 0.46f, cy - r * 0.08f);
                path.lineTo(cx - r * 0.18f, cy - r * 0.44f);
                path.lineTo(cx + r * 0.38f, cy - r * 0.44f);
                c.drawPath(path, paint);
                // Open rear tailgate raised on right
                c.drawLine(cx + r * 0.38f, cy - r * 0.44f, cx + r * 0.88f, cy - r * 0.68f, paint);
                // Rear lower bumper
                c.drawLine(cx + r * 0.80f, cy + r * 0.08f, cx + r * 0.84f, cy + r * 0.32f, paint);
            }
            // Undercarriage + wheels
            c.drawLine(cx - r * 0.28f, cy + r * 0.32f, cx + r * 0.28f, cy + r * 0.32f, paint);
            c.drawCircle(cx - r * 0.50f, cy + r * 0.36f, r * 0.19f, paint);
            c.drawCircle(cx + r * 0.50f, cy + r * 0.36f, r * 0.19f, paint);
        }

        private void drawMusicNote(Canvas c, float cx, float cy, float r) {
            // Double eighth notes
            c.drawCircle(cx - r * 0.44f, cy + r * 0.50f, r * 0.22f, paint);
            c.drawCircle(cx + r * 0.42f, cy + r * 0.36f, r * 0.22f, paint);
            path.reset();
            path.moveTo(cx - r * 0.22f, cy + r * 0.50f);
            path.lineTo(cx - r * 0.22f, cy - r * 0.56f);
            path.lineTo(cx + r * 0.64f, cy - r * 0.72f);
            path.lineTo(cx + r * 0.64f, cy + r * 0.36f);
            c.drawPath(path, paint);
        }

        private void drawMediaPlay(Canvas c, float cx, float cy, float r) {
            path.reset();
            path.moveTo(cx - r * 0.42f, cy - r * 0.64f);
            path.lineTo(cx + r * 0.64f, cy);
            path.lineTo(cx - r * 0.42f, cy + r * 0.64f);
            path.close();
            c.drawPath(path, fillPaint);
        }

        private void drawMediaPause(Canvas c, float cx, float cy, float r) {
            rect.set(cx - r * 0.50f, cy - r * 0.62f, cx - r * 0.14f, cy + r * 0.62f);
            c.drawRoundRect(rect, r * 0.10f, r * 0.10f, fillPaint);
            rect.set(cx + r * 0.14f, cy - r * 0.62f, cx + r * 0.50f, cy + r * 0.62f);
            c.drawRoundRect(rect, r * 0.10f, r * 0.10f, fillPaint);
        }

        private void drawMediaSkip(Canvas c, float cx, float cy, float r, boolean next) {
            float dir = next ? 1f : -1f;
            // Solid triangle pointing right (next) or left (prev)
            path.reset();
            path.moveTo(cx - dir * r * 0.58f, cy - r * 0.56f);
            path.lineTo(cx + dir * r * 0.28f, cy);
            path.lineTo(cx - dir * r * 0.58f, cy + r * 0.56f);
            path.close();
            c.drawPath(path, fillPaint);
            // Vertical bar on the edge
            float bx = cx + dir * r * 0.48f;
            rect.set(bx - r * 0.12f, cy - r * 0.56f, bx + r * 0.12f, cy + r * 0.56f);
            c.drawRoundRect(rect, r * 0.08f, r * 0.08f, fillPaint);
        }

        private void drawAppsGrid(Canvas c, float cx, float cy, float r) {
            // Clean 3x3 rounded squares app drawer icon
            float step = r * 0.56f;
            float half = r * 0.17f;
            float cr = r * 0.08f;
            for (int row = -1; row <= 1; row++) {
                for (int col = -1; col <= 1; col++) {
                    float x = cx + col * step;
                    float y = cy + row * step;
                    rect.set(x - half, y - half, x + half, y + half);
                    c.drawRoundRect(rect, cr, cr, paint);
                }
            }
        }

        private void drawAudioSource(Canvas c, float cx, float cy, float r) {
            // iPhone-style AirPlay / audio output icon: concentric arcs + bottom triangle
            float oy = cy - r * 0.08f;
            for (float rad : new float[]{r * 0.36f, r * 0.72f}) {
                rect.set(cx - rad, oy - rad, cx + rad, oy + rad);
                c.drawArc(rect, 145f, 250f, false, paint);
            }
            c.drawCircle(cx, oy, r * 0.11f, fillPaint);
            path.reset();
            path.moveTo(cx, cy + r * 0.28f);
            path.lineTo(cx - r * 0.44f, cy + r * 0.80f);
            path.lineTo(cx + r * 0.44f, cy + r * 0.80f);
            path.close();
            c.drawPath(path, fillPaint);
        }

        private void drawTripRoad(Canvas c, float cx, float cy, float r) {
            // Perspective highway road with center dashed line
            c.drawLine(cx - r * 0.72f, cy + r * 0.74f, cx - r * 0.24f, cy - r * 0.74f, paint);
            c.drawLine(cx + r * 0.72f, cy + r * 0.74f, cx + r * 0.24f, cy - r * 0.74f, paint);
            c.drawLine(cx, cy - r * 0.62f, cx, cy - r * 0.30f, paint);
            c.drawLine(cx, cy - r * 0.08f, cx, cy + r * 0.24f, paint);
            c.drawLine(cx, cy + r * 0.46f, cx, cy + r * 0.74f, paint);
        }

        private void drawCamera(Canvas c, float cx, float cy, float r) {
            // Minimalist rear camera body + top hump + lens circle
            rect.set(cx - r * 0.78f, cy - r * 0.36f, cx + r * 0.78f, cy + r * 0.62f);
            c.drawRoundRect(rect, r * 0.20f, r * 0.20f, paint);
            path.reset();
            path.moveTo(cx - r * 0.36f, cy - r * 0.36f);
            path.lineTo(cx - r * 0.22f, cy - r * 0.64f);
            path.lineTo(cx + r * 0.22f, cy - r * 0.64f);
            path.lineTo(cx + r * 0.36f, cy - r * 0.36f);
            c.drawPath(path, paint);
            c.drawCircle(cx, cy + r * 0.13f, r * 0.28f, paint);
        }

        private void drawWiper(Canvas c, float cx, float cy, float r) {
            // Windshield arc + upright service-position wiper blade + pivot dot
            rect.set(cx - r * 0.86f, cy - r * 0.62f, cx + r * 0.86f, cy + r * 1.10f);
            c.drawArc(rect, 210f, 120f, false, paint);
            c.drawLine(cx - r * 0.74f, cy - r * 0.19f, cx - r * 0.42f, cy + r * 0.56f, paint);
            c.drawLine(cx + r * 0.74f, cy - r * 0.19f, cx + r * 0.42f, cy + r * 0.56f, paint);
            c.drawLine(cx - r * 0.42f, cy + r * 0.56f, cx + r * 0.42f, cy + r * 0.56f, paint);
            // Upright wiper arm (service position)
            c.drawLine(cx, cy + r * 0.56f, cx + r * 0.28f, cy - r * 0.46f, paint);
            c.drawCircle(cx, cy + r * 0.56f, r * 0.10f, fillPaint);
        }
    }
}
