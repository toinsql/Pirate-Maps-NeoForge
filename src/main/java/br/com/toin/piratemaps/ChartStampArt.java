package br.com.toin.piratemaps;

import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import javax.imageio.ImageIO;
import net.minecraft.resources.ResourceLocation;

final class ChartStampArt {
    private static final List<String> MOTIFS = List.of("anchor", "rose", "waves");
    static final int COUNT = MOTIFS.size();
    static final ResourceLocation TREASURE = texture("treasure");

    static String name(int variant) { return MOTIFS.get(variant); }

    static ResourceLocation motif(int variant) { return texture(name(variant)); }

    private static ResourceLocation texture(String name) { return PirateMaps.key("textures/gui/ink/stamp_" + name + ".png"); }

    static PaperShape paint(boolean clue, int motif, PaperShape.Point anchor) {
        var mask = clue ? Masks.TREASURE : Masks.STAMPS.get(motif);
        double size = clue ? 1.5 : 2;
        double pixel = size / mask.getWidth();
        double left = anchor.x() - size / 2, top = anchor.z() - size / 2;
        var path = new Path2D.Double();
        for (int y = 0; y < mask.getHeight(); y++) {
            for (int x = 0; x < mask.getWidth(); x++) {
                if ((mask.getRGB(x, y) >>> 24) >= 128) {
                    path.append(new Rectangle2D.Double(left + x * pixel, top + y * pixel, pixel, pixel), false);
                }
            }
        }
        return PaperShape.painted(path);
    }

    private static final class Masks {
        private static final BufferedImage TREASURE = read(ChartStampArt.TREASURE);
        private static final List<BufferedImage> STAMPS = MOTIFS.stream().map(ChartStampArt::texture).map(Masks::read).toList();

        private static BufferedImage read(ResourceLocation texture) {
            try (var stream = ChartStampArt.class.getResourceAsStream("/assets/" + texture.getNamespace() + "/" + texture.getPath())) {
                if (stream == null) throw new IOException("Missing ink mask " + texture);
                return ImageIO.read(stream);
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }
    }
}
