package com.jstore.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Map;

/** Draws QR codes and images at the size of a Minecraft map (128x128). */
final class QrCodes {
    static final int SIZE = 128;

    private QrCodes() {
    }

    /** @return a 128x128 image, or null if the text cannot be encoded or is too large for the map */
    static BufferedImage render(String text) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.L);
            BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints);
            int modules = matrix.getWidth();
            if (modules > SIZE) {
                return null;
            }
            int scale = Math.max(1, SIZE / modules);
            int offset = (SIZE - modules * scale) / 2;
            BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, SIZE, SIZE);
                g.setColor(Color.BLACK);
                for (int y = 0; y < modules; y++) {
                    for (int x = 0; x < modules; x++) {
                        if (matrix.get(x, y)) {
                            g.fillRect(offset + x * scale, offset + y * scale, scale, scale);
                        }
                    }
                }
            } finally {
                g.dispose();
            }
            return image;
        } catch (WriterException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Scales any image to fit the map, keeping the aspect ratio on a white background. */
    static BufferedImage fit(BufferedImage source) {
        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, SIZE, SIZE);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double factor = Math.min((double) SIZE / source.getWidth(), (double) SIZE / source.getHeight());
            int w = Math.max(1, (int) Math.round(source.getWidth() * factor));
            int h = Math.max(1, (int) Math.round(source.getHeight() * factor));
            g.drawImage(source, (SIZE - w) / 2, (SIZE - h) / 2, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
