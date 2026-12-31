package ua.borya.control;

import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Рахує матеріали прямо з файлу .litematic. */
final class Schematic {
    private Schematic() {
    }

    static Map<String, Integer> materials(Path file) throws IOException {
        NbtCompound root = NbtIo.readCompressed(file, NbtSizeTracker.ofUnlimitedBytes());
        Map<String, Integer> result = new LinkedHashMap<>();
        NbtCompound regions = root.getCompoundOrEmpty("Regions");
        for (String name : regions.getKeys()) {
            NbtCompound region = regions.getCompoundOrEmpty(name);
            NbtCompound size = region.getCompoundOrEmpty("Size");
            long volume = (long) Math.abs(size.getInt("x", 0)) * Math.abs(size.getInt("y", 0))
                    * Math.abs(size.getInt("z", 0));
            NbtList palette = region.getListOrEmpty("BlockStatePalette");
            long[] data = region.getLongArray("BlockStates").orElse(new long[0]);
            if (volume <= 0 || volume > 16_000_000 || palette.isEmpty()) continue;
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            int[] counts = new int[palette.size()];
            long mask = (1L << bits) - 1;
            for (long i = 0; i < volume; i++) {
                long start = i * bits;
                int word = (int) (start >>> 6), shift = (int) (start & 63);
                if (word >= data.length) break;
                long value = data[word] >>> shift;
                // значення може переходити в наступне число
                if (shift + bits > 64 && word + 1 < data.length) value |= data[word + 1] << (64 - shift);
                int index = (int) (value & mask);
                if (index < counts.length) counts[index]++;
            }
            for (int i = 0; i < counts.length; i++) add(result, palette.getCompoundOrEmpty(i), counts[i]);
        }
        return result;
    }

    private static void add(Map<String, Integer> result, NbtCompound state, int count) {
        Identifier id = Identifier.tryParse(state.getString("Name", ""));
        if (id == null || count == 0 || !Registries.BLOCK.containsId(id)) return;
        NbtCompound properties = state.getCompoundOrEmpty("Properties");
        // двері, ліжка й високі рослини - один предмет на два блоки
        if (properties.getString("half", "").equals("upper") || properties.getString("part", "").equals("head")) return;
        if (properties.getString("type", "").equals("double") && id.getPath().endsWith("_slab")) count *= 2;
        Item item = Registries.BLOCK.get(id).asItem();
        if (item == Items.AIR) return;
        result.merge(Registries.ITEM.getId(item).toString(), count, Integer::sum);
    }
}
