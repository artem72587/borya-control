package ua.borya.control;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

/** Baritone лише через reflection. Викликати з клієнтського потоку. */
public final class BaritoneBridge {
    private BaritoneBridge() {}

    /** @return порожній рядок, якщо команду виконано, інакше текст помилки */
    public static String execute(String command) {
        if (command.contains("\n")) {
            for (String line : command.split("\n")) {
                String error = execute(line);
                if (!error.isEmpty()) return error;
            }
            return "";
        }
        String text = command.strip();
        if (text.startsWith("#")) text = text.substring(1).strip();
        if (text.isEmpty()) return "порожня команда";
        text = withSchematicExtension(text);
        try {
            Class<?> api = Class.forName("baritone.api.BaritoneAPI");
            Object provider = api.getMethod("getProvider").invoke(null);
            Object baritone = call(provider, "getPrimaryBaritone");
            Object manager = call(baritone, "getCommandManager");
            Method execute = find(manager.getClass(), "execute", String.class);
            Object result = execute.invoke(manager, text);
            return Boolean.FALSE.equals(result) ? "Baritone не знає команду: " + text : "";
        } catch (ClassNotFoundException e) {
            return "Baritone не встановлено";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return "помилка Baritone: " + cause;
        }
    }

    /** «build дім» -> «build дім.litematic», якщо такий файл є в теці schematics. */
    private static String withSchematicExtension(String text) {
        String[] parts = text.split("\\s+");
        if (parts.length < 2 || !parts[0].equalsIgnoreCase("build") || parts[1].contains(".")) return text;
        Path folder = FabricLoader.getInstance().getGameDir().resolve("schematics");
        for (String extension : new String[] {".litematic", ".schem", ".schematic"}) {
            if (Files.exists(folder.resolve(parts[1] + extension))) {
                parts[1] += extension;
                return String.join(" ", parts);
            }
        }
        return text;
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        return find(target.getClass(), name).invoke(target);
    }

    /** Шукає метод спершу в інтерфейсах, щоб не впертися в непублічний клас реалізації. */
    private static Method find(Class<?> type, String name, Class<?>... params) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Class<?> face : current.getInterfaces()) {
                try {
                    return face.getMethod(name, params);
                } catch (NoSuchMethodException ignored) {
                    // пробуємо наступний
                }
            }
        }
        return type.getMethod(name, params);
    }
}
