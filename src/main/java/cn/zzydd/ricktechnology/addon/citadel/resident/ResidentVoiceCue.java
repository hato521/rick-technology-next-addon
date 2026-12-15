package cn.zzydd.ricktechnology.addon.citadel.resident;

import net.minecraft.sounds.SoundSource;

import java.util.Locale;

/** Server voice policy and registry keys. AddonSounds binds each variant to one client asset in sounds.json. */
public enum ResidentVoiceCue {
    TRADE_SUCCESS(12, 60, 100),
    TRADE_FAIL(9, 60, 100),
    BROWSE_NO_BUY(11, 0, 35),
    IDLE(12, 600, 15),
    HOSTILE(12, 240, 35, SoundSource.HOSTILE, false),
    EXIT(6, 0, 100),
    ENTRY(3, 0, 50),
    TRADE_OPEN(3, 0, 100),
    COMBAT_ALERT(3, 40, 100, SoundSource.HOSTILE, false),
    ESCAPE_ATTEMPT(3, 0, 100, SoundSource.NEUTRAL, true),
    EXIT_STUCK(4, 0, 100),
    HURT(4, 60, 40),
    DEATH(4, 0, 100, SoundSource.NEUTRAL, true);

    public static final int RANGE = 16;
    private final String key = name().toLowerCase(Locale.ROOT);
    private final int variants;
    final int cooldown;
    final int chance;
    final SoundSource source;
    final boolean urgent;

    ResidentVoiceCue(int variants, int cooldown, int chance) {
        this(variants, cooldown, chance, SoundSource.NEUTRAL, false);
    }

    ResidentVoiceCue(int variants, int cooldown, int chance, SoundSource source, boolean urgent) {
        this.variants = variants;
        this.cooldown = cooldown;
        this.chance = chance;
        this.source = source;
        this.urgent = urgent;
    }

    public int variants() { return variants; }
    public String soundKey(int variant) { return "citadel.rick." + key + "." + (variant + 1); }
}
