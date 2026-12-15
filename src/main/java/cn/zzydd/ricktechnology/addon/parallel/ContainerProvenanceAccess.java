package cn.zzydd.ricktechnology.addon.parallel;

/** A byte on the physical block entity; persisted by the narrow BlockEntity Mixin. */
public interface ContainerProvenanceAccess {
    byte rtaddon$containerOrigin();
    void rtaddon$containerOrigin(byte value);
}
