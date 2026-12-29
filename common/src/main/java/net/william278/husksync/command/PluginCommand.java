/*
 * This file is part of HuskSync, licensed under the Apache License 2.0.
 *
 *  Copyright (c) William278 <will27528@gmail.com>
 *  Copyright (c) contributors
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package net.william278.husksync.command;

import kr.gomsv.kokonutCore.api.util.ServerNicknameUtil;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.william278.husksync.HuskSync;
import net.william278.husksync.user.CommandUser;
import net.william278.husksync.user.OnlineUser;
import net.william278.husksync.user.User;
import net.william278.uniform.BaseCommand;
import net.william278.uniform.Command;
import net.william278.uniform.Permission;
import net.william278.uniform.element.ArgumentElement;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

public abstract class PluginCommand extends Command {

    protected final HuskSync plugin;

    protected PluginCommand(@NotNull String name, @NotNull List<String> aliases, @NotNull Permission.Default defPerm,
                            @NotNull ExecutionScope scope, @NotNull HuskSync plugin) {
        super(name, aliases, getDescription(plugin, name), new Permission(createPermission(name), defPerm), scope);
        this.plugin = plugin;
    }

    private static String commandKey(String name) {
        return switch (name) {
            case "동기화" -> "husksync";
            case "동기화데이터" -> "userdata";
            case "동기화인벤토리" -> "inventory";
            case "동기화엔더상자" -> "enderchest";
            default -> name;
        };
    }

    private static String getDescription(@NotNull HuskSync plugin, @NotNull String name) {
        return plugin.getLocales().getRawLocale("%s_command_description".formatted(commandKey(name))).orElse("");
    }

    @NotNull
    private static String createPermission(@NotNull String name, @NotNull String... sub) {
        return "husksync.command." + commandKey(name) + (sub.length > 0 ? "." + String.join(".", sub) : "");
    }

    @NotNull
    protected String getPermission(@NotNull String... sub) {
        return createPermission(this.getName(), sub);
    }

    @NotNull
    @SuppressWarnings("rawtypes")
    protected CommandUser user(@NotNull BaseCommand base, @NotNull CommandContext context) {
        return adapt(base.getUser(context.getSource()));
    }

    @NotNull
    protected Permission needsOp(@NotNull String... nodes) {
        return new Permission(getPermission(nodes), Permission.Default.IF_OP);
    }

    @NotNull
    protected CommandUser adapt(net.william278.uniform.CommandUser user) {
        return user.getUuid() == null ? plugin.getConsole() : plugin.getOnlineUser(user.getUuid()).orElseThrow();
    }

    /** 에고버스: 공백 전까지 읽는다. readString() 은 따옴표 없는 한글 별명에서 멈춘다. */
    @NotNull
    private static String readName(@NotNull com.mojang.brigadier.StringReader reader) throws CommandSyntaxException {
        if (reader.canRead() && com.mojang.brigadier.StringReader.isQuotedStringStart(reader.peek())) return reader.readString();
        final int start = reader.getCursor();
        while (reader.canRead() && !Character.isWhitespace(reader.peek())) reader.skip();
        return reader.getString().substring(start, reader.getCursor());
    }

    @NotNull
    private static String displayName(@NotNull User user) {
        return ServerNicknameUtil.displayName(user.getUuid(), user.getName());
    }

    @NotNull
    private java.util.Optional<User> userByNickname(@NotNull String nickname) {
        return ServerNicknameUtil.findUuidByNickname(nickname).flatMap(plugin.getDatabase()::getUser);
    }

    @NotNull
    @SuppressWarnings("SameParameterValue")
    protected <S> ArgumentElement<S, OnlineUser> onlineUser(@NotNull String name) {
        return new ArgumentElement<>(name, reader -> {
            final String username = readName(reader);
            return plugin.getOnlineUsers().stream()
                    .filter(user -> username.equalsIgnoreCase(user.getName()) || username.equalsIgnoreCase(displayName(user)))
                    .findFirst().orElse(null);
        }, (context, builder) -> {
            plugin.getOnlineUsers().forEach(u -> builder.suggest(displayName(u)));
            return builder.buildFuture();
        });
    }

    @NotNull
    protected <S> ArgumentElement<S, User> user(@NotNull String name) {
        return new ArgumentElement<>(name, reader -> {
            final String username = readName(reader);
            return plugin.getDatabase().getUserByName(username).or(() -> userByNickname(username)).orElseThrow(
                    () -> new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(new com.mojang.brigadier.LiteralMessage("플레이어 또는 스냅샷을 확인해 주십시오.")).createWithContext(reader)
            );
        }, (context, builder) -> {
            plugin.getOnlineUsers().forEach(u -> builder.suggest(displayName(u)));
            return builder.buildFuture();
        });
    }

    @NotNull
    protected  <S> ArgumentElement<S, UUID> versionUuid() {
        return new ArgumentElement<>("스냅샷", reader -> {
            try {
                return UUID.fromString(reader.readString());
            } catch (IllegalArgumentException e) {
                throw new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(new com.mojang.brigadier.LiteralMessage("플레이어 또는 스냅샷을 확인해 주십시오.")).createWithContext(reader);
            }
        }, (context, builder) -> {
            try {
                plugin.getDatabase().getAllSnapshots(context.getArgument("플레이어", User.class))
                        .stream().sorted(Comparator.comparing(d -> d.getTimestamp().toEpochSecond()))
                        .forEach(id -> builder.suggest(id.getId().toString()));
                return builder.buildFuture();
            } catch (IllegalArgumentException e) {
                return builder.buildFuture();
            }
        });
    }

    public enum Type {

        HUSKSYNC_COMMAND(HuskSyncCommand::new),
        USERDATA_COMMAND(UserDataCommand::new),
        INVENTORY_COMMAND(InventoryCommand::new),
        ENDER_CHEST_COMMAND(EnderChestCommand::new);

        public final Function<HuskSync, PluginCommand> commandSupplier;

        Type(@NotNull Function<HuskSync, PluginCommand> supplier) {
            this.commandSupplier = supplier;
        }

        @NotNull
        public PluginCommand supply(@NotNull HuskSync plugin) {
            return commandSupplier.apply(plugin);
        }

        @NotNull
        public static PluginCommand[] create(@NotNull HuskSync plugin) {
            return Arrays.stream(values()).map(type -> type.supply(plugin))
                    .filter(command -> !plugin.getSettings().isCommandDisabled(command))
                    .toArray(PluginCommand[]::new);
        }

    }

}