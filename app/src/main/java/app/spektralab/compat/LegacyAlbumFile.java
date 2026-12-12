/* SpektraLab Android — SPDX-License-Identifier: GPL-3.0-or-later */
package app.spektralab.compat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/** Pre-Q MediaStore has no pending rows. Finish a hidden sibling first, then index it. */
public final class LegacyAlbumFile {
    private LegacyAlbumFile() {}

    public interface Index<T> { T insert(File complete) throws IOException; }

    public static <T> T publish(File source, File album, String name, Index<T> index)
            throws IOException {
        if (source == null || !source.isFile()) throw new IOException("Missing export source");
        if (album == null) throw new IOException("Missing album directory");
        if (index == null) throw new IOException("Missing album indexer");
        if (name == null || name.isEmpty() || name.startsWith(".")
                || !name.equals(new File(name).getName())) throw new IOException("Invalid export name");
        if (!album.isDirectory() && !album.mkdirs() && !album.isDirectory()) {
            throw new IOException("Cannot create album directory");
        }
        final long expected = source.length();
        if (expected == 0) throw new IOException("Empty export");
        final File partial = File.createTempFile(".spk-", ".tmp", album);
        File reserved = null;
        boolean indexed = false;
        try {
            try (FileInputStream in = new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(partial)) {
                final byte[] buf = new byte[262144];
                for (int n; (n = in.read(buf)) != -1;) out.write(buf, 0, n);
            }
            if (partial.length() != expected) throw new IOException("Incomplete album copy");
            final int dot = name.lastIndexOf('.');
            final String stem = dot < 0 ? name : name.substring(0, dot);
            final String ext = dot < 0 ? "" : name.substring(dot);
            for (int i = 0; i < 1000; ++i) {
                File f = new File(album, i == 0 ? name : stem + "_" + i + ext);
                if (f.createNewFile()) { reserved = f; break; }
            }
            if (reserved == null) throw new IOException("Cannot reserve album file");
            // Do not rely on File.renameTo replacing an already-created file:
            // Android OEM filesystems disagree about that. The final name is
            // reserved first; copy the hidden complete bytes into it, then index.
            try (FileInputStream in = new FileInputStream(partial);
                 FileOutputStream out = new FileOutputStream(reserved, false)) {
                final byte[] buf = new byte[262144];
                for (int n; (n = in.read(buf)) != -1;) out.write(buf, 0, n);
                out.getFD().sync();
            }
            if (reserved.length() != expected) throw new IOException("Incomplete published file");
            T result = index.insert(reserved);
            if (result == null) throw new IOException("MediaStore returned no row");
            indexed = true;
            return result;
        } finally {
            if (!indexed && reserved != null) reserved.delete(); // never an older export
            partial.delete();
        }
    }
}
