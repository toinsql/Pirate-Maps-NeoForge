package br.com.toin.piratemaps;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.DyeColor;

/** Applies the same resource-pack ink and parchment shades to both views of the paper. */
final class ClientChartPalette extends SimplePreparableReloadListener<int[]> {
    private static final int[] DYES = Arrays.stream(DyeColor.values()).mapToInt(DyeColor::getTextureDiffuseColor).toArray();
    private static final int WIDTH = 256;
    private static final int[] DEFAULT = new int[0];
    private static int[] shades = DEFAULT;

    @Override
    protected int[] prepare(ResourceManager manager, ProfilerFiller profiler) {
        var resource = manager.getResource(PirateMaps.key("textures/gui/chart_palette.png"));
        if (resource.isEmpty()) return DEFAULT;
        try (var stream = resource.get().open(); var image = NativeImage.read(stream)) {
            if (image.getWidth() == WIDTH && image.getHeight() == 1) {
                int[] palette = new int[WIDTH];
                for (int x = 0; x < WIDTH; x++) palette[x] = image.getPixelRGBA(x, 0);
                return palette;
            }
            LogUtils.getLogger().warn("Pirate Maps chart_palette.png must be 256 by 1 pixels");
        } catch (IOException error) {
            LogUtils.getLogger().warn("Unable to read the Pirate Maps chart palette", error);
        }
        return DEFAULT;
    }

    @Override
    protected void apply(int[] palette, ResourceManager manager, ProfilerFiller profiler) {
        if (Arrays.equals(shades, palette)) return;
        shades = palette;
        ClientChartArtwork.clearTextures(Minecraft.getInstance());
    }

    static void tint(NativeImage image) {
        if (shades.length == 0) return;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getPixelRGBA(x, y);
                int tint = tintPixel(pixel);
                if (tint != pixel) image.setPixelRGBA(x, y, tint);
            }
        }
    }

    private static int tintPixel(int pixel) {
        if (pixel >>> 24 == 0) return pixel;
        int red = pixel & 255, green = pixel >> 8 & 255, blue = pixel >> 16 & 255;
        // Preserve saturated paint and special marks. The parchment and its engraving are warm neutrals.
        if (red < green || green < blue || red - green > 48) return pixel;
        int luminosity = (54 * red + 183 * green + 19 * blue) / 256;
        int shade = shades[luminosity];
        int amount = shade >>> 24;
        if (amount == 0) return pixel;
        int rgb = red << 16 | green << 8 | blue;
        for (int dye : DYES) if ((dye & 0xFFFFFF) == rgb) return pixel;
        return pixel & 0xFF000000 | blend(red, shade & 255, amount)
                | blend(green, shade >> 8 & 255, amount) << 8 | blend(blue, shade >> 16 & 255, amount) << 16;
    }

    private static int blend(int original, int target, int amount) {
        return (original * (255 - amount) + target * amount + 127) / 255;
    }
}
