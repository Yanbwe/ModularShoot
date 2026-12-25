package org.yanbwe.modularshoot.datapack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.packs.resources.ResourceManager;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The server-unavailable hint is DEBUG on a client initial reload and WARN only without a reload context. */
class ReloadLogLevelTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), java.util.Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static final String UNAVAILABLE = "MinecraftServer unavailable after datapack reload";

    private static RegistryAccess emptyAccess() {
        return new RegistryAccess.ImmutableRegistryAccess(List.of());
    }

    @Test
    void clientInitialReloadWithResourcesLogsUnavailableAtDebugOnly() {
        try (LogCapture logs = new LogCapture(Level.DEBUG)) {
            DatapackReloadListener.handleReloadComplete(emptyAccess(), ResourceManager.Empty.INSTANCE);

            List<String> unavailable = logs.messagesContaining(UNAVAILABLE);
            assertEquals(1, unavailable.size(), "one server-unavailable hint is emitted: " + unavailable);
            assertTrue(unavailable.get(0).startsWith("DEBUG|"),
                    "a client initial reload has resources but no server, so the hint is DEBUG: " + unavailable);
            assertTrue(logs.atLevel(Level.WARN).stream().noneMatch(message -> message.contains(UNAVAILABLE)),
                    "the normal client initial reload must not warn about the absent server: " + unavailable);
        }
    }

    @Test
    void headlessReloadWithoutResourcesKeepsWarn() {
        try (LogCapture logs = new LogCapture(Level.DEBUG)) {
            DatapackReloadListener.handleReloadComplete(emptyAccess());

            List<String> unavailable = logs.messagesContaining(UNAVAILABLE);
            assertEquals(1, unavailable.size(), "one server-unavailable hint is emitted: " + unavailable);
            assertTrue(unavailable.get(0).startsWith("WARN|"),
                    "without a server or reload resources the missing context remains a WARN: " + unavailable);
        }
    }

    /** Collects formatted root-logger events at DEBUG and above for one test. */
    private static final class LogCapture extends AbstractAppender implements AutoCloseable {
        private final Logger root;
        private final Level previousLevel;
        private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

        LogCapture(Level level) {
            super("reload-log-level-test-" + UUID.randomUUID(), null, null, false, new Property[0]);
            this.root = (Logger) LogManager.getRootLogger();
            this.previousLevel = root.getLevel();
            start();
            root.addAppender(this);
            root.setLevel(level);
        }

        @Override
        public void append(LogEvent event) {
            messages.add(event.getLevel().name() + "|" + event.getLoggerName() + "|"
                    + event.getMessage().getFormattedMessage());
        }

        List<String> messagesContaining(String needle) {
            synchronized (messages) {
                return messages.stream().filter(message -> message.contains(needle)).toList();
            }
        }

        List<String> atLevel(Level level) {
            synchronized (messages) {
                return messages.stream().filter(message -> message.startsWith(level.name() + "|")).toList();
            }
        }

        @Override
        public void close() {
            root.removeAppender(this);
            stop();
            root.setLevel(previousLevel);
        }
    }
}
