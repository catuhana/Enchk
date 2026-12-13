package io.github.catuhana.enchk.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.RedirectModifier;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.github.catuhana.enchk.command.arguments.ExcludingArgument;
import io.github.catuhana.enchk.mixin.commands.flag.ArgumentCommandNodeAccessor;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.function.Function;
import java.util.regex.Pattern;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.getActiveDispatcher;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

public final class Flag<T> {
    private final String name;
    @Nullable
    private final Character shortName;
    private final T defaultValue;

    private Flag(String name, @Nullable Character shortName, T defaultValue) {
        this.name = name;
        this.shortName = shortName;
        this.defaultValue = defaultValue;
    }

    public static <T> Flag.Builder<T> of(String name) {
        return new Builder<>(name);
    }

    public static Flag.Builder<Boolean> ofFlag(String name) {
        return new Builder<Boolean>(name).withDefaultValue(false);
    }

    public static boolean isFlag(String argument) {
        return (argument.startsWith("-") && argument.length() == 2) || argument.startsWith("--");
    }

    public static <S> S getActualSource(ParseResults<S> parse) {
        return getActualSource(parse.getContext().build(parse.getReader().getString()));
    }

    @SuppressWarnings("unchecked")
    public static <S> S getActualSource(CommandContext<S> ctx) {
        CommandDispatcher<FabricClientCommandSource> activeDispatcher = getActiveDispatcher();
        if (activeDispatcher != null && ctx.getRootNode() != activeDispatcher.getRoot() && ctx.getSource() instanceof FabricClientCommandSource fabricSource) {
            // we're in the completion dispatcher, reparse using the real dispatcher to get the redirects
            return (S) getActualSource(activeDispatcher.parse(
                    StringRange.encompassing(ctx.getRange(), ctx.getLastChild().getRange()).get(ctx.getInput()),
                    fabricSource
            ));
        }

        S source = ctx.getSource();
        do {
            if (ctx.hasNodes()) {
                RedirectModifier<S> redirectModifier = ctx.getRedirectModifier();
                if (redirectModifier != null) {
                    try {
                        Collection<S> newSources = redirectModifier.apply(ctx.copyFor(source));
                        if (newSources.size() != 1) {
                            return source;
                        }
                        source = newSources.iterator().next();
                    } catch (CommandSyntaxException e) {
                        return source;
                    }
                }
            }
            ctx = ctx.getChild();
        } while (ctx != null);

        return source;
    }

    @Nullable
    public String getShortFlag() {
        return shortName == null ? null : "-" + shortName;
    }

    public String getFlag() {
        return "--" + name;
    }

    public T getDefaultValue() {
        return defaultValue;
    }

    private void addExclusion(LiteralCommandNode<FabricClientCommandSource> baseNode) {
        Collection<CommandNode<FabricClientCommandSource>> children = baseNode.getChildren();
        for (CommandNode<FabricClientCommandSource> childDowncasted : children) {
            if (childDowncasted instanceof ArgumentCommandNodeAccessor<?> child) {
                ArgumentType<?> argument = child.getArgumentType();
                if (argument instanceof ExcludingArgument<?, ?> excluding) {
                    excluding.exclusions.add(ExcludingArgument.Exclusion.forFlag(this));
                } else {
                    ArgumentType<?> excluding = ExcludingArgument.excluding(argument, ExcludingArgument.Exclusion.forFlag(this));
                    child.setArgumentType(excluding);
                }
            }
        }
    }

    private void addLiteralFlagToCommand(String literal, CommandDispatcher<FabricClientCommandSource> dispatcher, LiteralCommandNode<FabricClientCommandSource> baseNode, Function<CommandContext<FabricClientCommandSource>, T> function) {
        dispatcher.register(baseNode.createBuilder()
                .then(literal(literal)
                        .redirect(baseNode, ctx -> ClientCommandHelper.withFlag(ctx.getSource(), this, function.apply(ctx)))
                        .executes(baseNode.getCommand())));
    }

    public void addToCommand(CommandDispatcher<FabricClientCommandSource> dispatcher, LiteralCommandNode<FabricClientCommandSource> baseNode, Function<CommandContext<FabricClientCommandSource>, T> function) {
        addExclusion(baseNode);

        addLiteralFlagToCommand(getFlag(), dispatcher, baseNode, function);
        if (shortName != null) {
            addLiteralFlagToCommand(getShortFlag(), dispatcher, baseNode, function);
        }
    }

    public static final class Builder<T> {
        private static final Pattern NAME_PATTERN = Pattern.compile("[a-z0-9][a-z0-9-]*");

        private final String name;
        @Nullable
        private Character shortName;
        private boolean hasSetDefaultValue = false;
        private T defaultValue;

        private Builder(String name) {
            if (!NAME_PATTERN.matcher(name).matches()) {
                throw new IllegalArgumentException("Flag name does not match the pattern " + NAME_PATTERN.pattern());
            }

            this.name = name;
            this.shortName = name.charAt(0);
        }

        public Builder<T> withDefaultValue(T defaultValue) {
            this.hasSetDefaultValue = true;
            this.defaultValue = defaultValue;
            return this;
        }

        public Flag<T> build() {
            if (!hasSetDefaultValue) {
                throw new IllegalStateException("Default value for flag not set");
            }
            return new Flag<>(name, shortName, defaultValue);
        }
    }
}
