package com.deanxbox.stats4us.test;

import com.deanxbox.stats4us.Stats4UsMod;
import com.deanxbox.stats4us.stats.StatResolver;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public class Stats4UsGameTest {
    private static List<String> run(MinecraftServer server, LevelBasedPermissionSet perms, String command) {
        List<String> out = new ArrayList<>();
        CommandSource sink = new CommandSource() {
            public void sendSystemMessage(Component c) { out.add(c.getString()); }
            public boolean acceptsSuccess() { return true; }
            public boolean acceptsFailure() { return true; }
            public boolean shouldInformAdmins() { return false; }
        };
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(sink).withPermission(perms), command);
        return out;
    }

    private static String ok(GameTestHelper helper, MinecraftServer server, String command) {
        String text = String.join(" | ", run(server, LevelBasedPermissionSet.GAMEMASTER, command));
        helper.assertTrue(!text.isEmpty(), "no output for: " + command);
        helper.assertTrue(!text.toLowerCase().contains("unknown") && !text.toLowerCase().contains("incorrect"), command + " -> " + text);
        return text;
    }

    @GameTest
    public void serviceStartsAndSnapshots(GameTestHelper helper) {
        helper.assertTrue(Stats4UsMod.statsService() != null, "StatsService should exist after server start");
        helper.assertTrue(Stats4UsMod.statsService().snapshot() != null, "snapshot should be produced");
        helper.succeed();
    }

    @GameTest
    public void commandsWork(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        String name = player.getGameProfile().name();
        String key = StatResolver.buildCatalog().get(0).key;

        ok(helper, server, "stats4us help");
        helper.assertTrue(ok(helper, server, "stats4us web").contains("http"), "web command should report an address");
        ok(helper, server, "stats4us stats jump");
        ok(helper, server, "stats4us set " + name + " 42 " + key);
        helper.assertTrue(ok(helper, server, "stats4us get " + name + " " + key).contains("(42)"), "get should show 42 after set");
        ok(helper, server, "stats4us add " + name + " 8 " + key);
        helper.assertTrue(ok(helper, server, "stats4us get " + name + " " + key).contains("(50)"), "get should show 50 after add");
        ok(helper, server, "stats4us hide " + name);
        helper.assertTrue(ok(helper, server, "stats4us hidden").contains(name), "hidden list should contain player");
        ok(helper, server, "stats4us unhide " + name);
        helper.assertTrue(run(server, LevelBasedPermissionSet.ALL, "stats4us help").stream().noneMatch(s -> s.contains("Stats4Us commands")), "non-ops must not run commands");
        helper.succeed();
    }

    @GameTest(maxTicks = 400)
    public void webDashboardServes(GameTestHelper helper) {
        int port = Stats4UsMod.config().web.port;
        HttpClient client = HttpClient.newHttpClient();
        CompletableFuture<String> result = CompletableFuture.supplyAsync(() -> {
            try {
                HttpResponse<String> page = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/")).build(), HttpResponse.BodyHandlers.ofString());
                HttpResponse<String> api = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/stats")).build(), HttpResponse.BodyHandlers.ofString());
                HttpResponse<String> bad = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/stats")).POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
                if (page.statusCode() != 200 || !page.body().toLowerCase().contains("<html")) return "index bad: " + page.statusCode();
                if (api.statusCode() != 200 || !api.body().trim().startsWith("{")) return "api bad: " + api.statusCode();
                if (bad.statusCode() != 405) return "post should be 405: " + bad.statusCode();
                return "ok";
            } catch (Exception e) {
                return "error: " + e;
            }
        });
        helper.succeedWhen(() -> {
            if (!result.isDone()) { try { Thread.sleep(20); } catch (InterruptedException ignored) { } } // ticks run faster than real time
            helper.assertTrue(result.isDone(), "waiting for HTTP");
            helper.assertValueEqual(result.join(), "ok", "web result");
        });
    }
}



