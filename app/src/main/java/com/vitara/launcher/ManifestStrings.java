package com.vitara.launcher;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Lee los textos del AndroidManifest compilado de un APK (para ver qué órdenes acepta una app). */
final class ManifestStrings {
    private ManifestStrings() {}

    static List<String> read(String apkPath) throws Exception {
        byte[] data;
        try (ZipFile z = new ZipFile(apkPath)) {
            ZipEntry e = z.getEntry("AndroidManifest.xml");
            try (InputStream in = z.getInputStream(e)) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                data = o.toByteArray();
            }
        }
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int chunk = 8; // tras la cabecera del XML viene el banco de textos
        int count = b.getInt(chunk + 8);
        int flags = b.getInt(chunk + 16);
        int stringsStart = b.getInt(chunk + 20);
        boolean utf8 = (flags & 0x100) != 0;
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            int off = chunk + stringsStart + b.getInt(chunk + 28 + i * 4);
            try {
                if (utf8) {
                    int p = off;
                    p += (data[p] & 0x80) != 0 ? 2 : 1;          // largo en caracteres
                    int len = data[p] & 0xFF;
                    if ((len & 0x80) != 0) { len = ((len & 0x7F) << 8) | (data[p + 1] & 0xFF); p += 2; } else p += 1;
                    out.add(new String(data, p, len, StandardCharsets.UTF_8));
                } else {
                    int len = b.getShort(off) & 0xFFFF;
                    int p = off + 2;
                    if ((len & 0x8000) != 0) { len = ((len & 0x7FFF) << 16) | (b.getShort(off + 2) & 0xFFFF); p += 2; }
                    out.add(new String(data, p, len * 2, StandardCharsets.UTF_16LE));
                }
            } catch (Exception ignored) { }
        }
        return new ArrayList<>(out);
    }
}
