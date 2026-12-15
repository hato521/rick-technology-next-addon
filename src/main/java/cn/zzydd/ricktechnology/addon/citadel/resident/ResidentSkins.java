package cn.zzydd.ricktechnology.addon.citadel.resident;

import net.minecraft.resources.ResourceLocation;
import java.util.List;

final class ResidentSkins {
    private static final List<String> IDS = List.of(
        "00a593a2266ddd39", "019f7bf667913f58", "05ec0090f39a8b14", "09a4c2de23a370a7", "0be9e82402b1b9d9",
        "14afdf135c43f1cf", "16331b73214acb11", "22fcab2d333174a2", "2c6e6e3ef7ba401e", "2ff488bed2f3ed18",
        "3186ea9d312cf3a5", "34bae69ac0b736ad", "34f7e0c3d569cb66", "41efdd5da958ff81", "4d447b4b7c016ad6",
        "4da258a2ccffe081", "57f29c8a93697ae0", "627bc4ba6c521fe6", "682ad7bec2c548f3", "692d441c92c9dc1a",
        "7259e818ed2729b7", "745ad53a7e775166", "7a6ae449e4be91fb", "7d902d32d6ff8cce", "8629abb6a7ec3cbd",
        "8edb5bbe61eb7399", "8f5d6df170c65908", "96b76791d6bc0864", "99787fd3a4a743a1", "9bc879e1bd35c75d",
        "9e743d0df9cf02c8", "a1d9b03256dba64d", "a5819fc3a7fac4ee", "aa8e9290da45d671", "b7a330d20c160b14",
        "ba0bb350aab2de2d", "c016343e73eff3ea", "d812fd92fa59f098", "e38b9665d45309d7", "e4b881911fca8d6a",
        "e4eee07881b6ee61", "f1dbef2f63417cc9"
    );
    private static final List<Integer> SLIM = List.of(0, 8, 12, 15, 20, 24, 25, 26, 28, 30, 34, 35, 36, 37, 41);
    private static final List<ResourceLocation> TEXTURES = IDS.stream().map(id -> new ResourceLocation("rick_technology_addon",
        "textures/entity/citadel/resident/" + id + ".png")).toList();

    private ResidentSkins() {}

    static int size() { return IDS.size(); }
    static boolean slim(int index) { return SLIM.contains(index); }
    static ResourceLocation texture(int index) { return TEXTURES.get(index); }
}
