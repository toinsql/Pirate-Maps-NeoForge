package br.com.toin.piratemaps;

import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

final class ClientTestCaptures {
    private final List<CompletableFuture<Void>> writes = new ArrayList<>();

    void take(Minecraft client, String name) {
        var target = client.gameDirectory.toPath().resolve("screenshots").resolve(name);
        var written = new CompletableFuture<Void>();
        writes.add(written);
        Screenshot.grab(client.gameDirectory, name, client.getMainRenderTarget(), message -> {
            LogUtils.getLogger().info("Visual QA {}: {}", name, message.getString());
            if (Files.isRegularFile(target)) written.complete(null);
            else written.completeExceptionally(new IllegalStateException("Screenshot was not saved: " + target));
        });
    }

    void await() {
        CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).orTimeout(20, TimeUnit.SECONDS).join();
    }
}
