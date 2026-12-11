package net.kztmc.mc.teamviewer;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;

import static net.kztmc.mc.teamviewer.TeamRenderer.extractName;

public class TvCommand {

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(
                    ClientCommands.literal("tv")
                            // /tv → メニューを開く
                            .executes(ctx -> {
                                Minecraft client = Minecraft.getInstance();
                                client.execute(() -> {
                                    client.setScreenAndShow(new ModMenuIntegration().getModConfigScreenFactory().create(client.gui.screen()));
                                });
                                return 1;
                            })

                            // /tv pmc <プレイヤー名> → 位置をチャットに出力
                            .then(ClientCommands.literal("pmc")
                                    .then(ClientCommands.argument("player", StringArgumentType.word())
                                            .suggests((ctx, builder) -> {
                                                // オートコンプリート：チームメンバー名を補完
                                                TeamData.getMembers().values().forEach(m -> {
                                                    if (m == null || m.name == null) return;
                                                    String name = extractName(m.name.getString());
                                                    if (!name.isEmpty()) builder.suggest(name);
                                                });
                                                return builder.buildFuture();
                                            })
                                            .executes(ctx -> {
                                                String target = StringArgumentType.getString(ctx, "player");
                                                Minecraft client = Minecraft.getInstance();

                                                if (client.player == null) {
                                                    ctx.getSource().sendError(Text.literal("You must be in a world to use this command."));
                                                    return 0;
                                                }

                                                // チームメンバーから名前検索
                                                TeamMemberData found = TeamData.getMembers().values().stream()
                                                        .filter(m -> {
                                                            if (m == null) return false;
                                                            return m.name != null && extractName(m.name.getString()).equalsIgnoreCase(target);
                                                        })
                                                        .findFirst()
                                                        .orElse(null);

                                                var playerName = found == null ? null : found.name;
                                                if (playerName == null) {
                                                    client.player.sendSystemMessage(Text.literal("§cPlayer §f" + target +  "§c is not on the team."));
                                                } else {
                                                    String displayName = extractName(playerName.getString());
                                                    String msg = String.format(
                                                            "§f%s§7's position: §eX=§e%.1f §eY=§e%.1f §eZ=§e%.1f §eW=§e%s",
                                                            displayName, found.x, found.y, found.z, found.world
                                                    );
                                                    client.player.sendSystemMessage(Text.literal(msg));
                                                }
                                                return 1;
                                            })
                                    )
                            )
            );
        });
    }
}
