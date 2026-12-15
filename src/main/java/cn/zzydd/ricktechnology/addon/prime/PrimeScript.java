package cn.zzydd.ricktechnology.addon.prime;

/** One server-authoritative step per line or choice window. */
public enum PrimeScript {
    P1("p1", 276), P2("p2", 131), FIRST_WAIT(null, 1200),
    LONELY("lonely", 26), SECOND_P3("p3", 309), SECOND_TAIL("p3_tail", 180), SECOND_WAIT(null, 1200),
    GOOD("good", 19), HELL_YES("hell_yes", 22), OKAY("okay", 23), WELCOME("welcome", 35),
    DECLINE("decline", 39), THREAT("p5", 44), ACCEPT_EXIT(null, 0), REFUSE_EXIT(null, 0), DONE(null, 0);

    public final String sound;
    public final int ticks;
    PrimeScript(String sound, int ticks) { this.sound = sound; this.ticks = ticks; }

    public boolean exit() { return this == ACCEPT_EXIT || this == REFUSE_EXIT; }
    public int round() { return this == FIRST_WAIT ? 1 : this == SECOND_WAIT ? 2 : 0; }
    public boolean playerVoice() {
        return this == LONELY || this == DECLINE || this == GOOD || this == HELL_YES || this == OKAY;
    }
    public PrimeScript next() {
        return switch (this) {
            case P1 -> P2;
            case P2 -> FIRST_WAIT;
            case FIRST_WAIT -> SECOND_TAIL;
            case LONELY -> SECOND_P3;
            case SECOND_P3, SECOND_TAIL -> SECOND_WAIT;
            case SECOND_WAIT, DECLINE -> THREAT;
            case GOOD, HELL_YES, OKAY -> WELCOME;
            case WELCOME -> ACCEPT_EXIT;
            case THREAT -> REFUSE_EXIT;
            default -> this;
        };
    }
    public PrimeScript answer(boolean join, int variant) {
        if (round() == 0) return this;
        if (join) return switch (variant) { case 0 -> GOOD; case 1 -> HELL_YES; default -> OKAY; };
        return this == FIRST_WAIT ? LONELY : DECLINE;
    }
    public String captionKey() {
        return "prime.rick_technology_addon." + (sound == null ? "question" : sound);
    }
}
