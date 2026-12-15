/**
 * 联动维护索引：以下路径相对 src/main/java/cn/zzydd/ricktechnology/addon/。
 * 反向引用（改接口/语义时同步核对）：
 * {@code server/SelectionService.java}
 * 此索引记录静态类型引用；事件、Mixin、资源和反射入口仍以对应注册点为准。
 */
package cn.zzydd.ricktechnology.addon.core;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-thread state machine: RESOLVING -> ARMED -> consumed.
 * Every new intent (including a panel confirmation) advances the generation.
 * An asynchronous completion can only arm the generation that created it.
 * Consuming does NOT advance it: the base mod's async continuation still belongs
 * to that shot, until another explicit intent supersedes it.
 */
public final class SelectionBook<T> {
    public record Key(UUID player, int hand) {}
    public record Token(Key key, long generation, long requestId) {}
    public record Slot<T>(Token token, T value, boolean armed) {}

    private final Map<Key, Long> generations = new HashMap<>();
    private final Map<Key, Slot<T>> slots = new HashMap<>();

    public Token begin(Key key, long requestId, T value) {
        Token token = new Token(key, advance(key), requestId);
        slots.put(key, new Slot<>(token, value, false));
        return token;
    }

    public boolean arm(Token token) {
        Slot<T> slot = slots.get(token.key());
        if (slot == null || !slot.token().equals(token) || !isCurrent(token)) return false;
        slots.put(token.key(), new Slot<>(token, slot.value(), true));
        return true;
    }

    public boolean isCurrent(Token token) {
        return generations.getOrDefault(token.key(), 0L) == token.generation();
    }

    public long revision(Key key) { return generations.getOrDefault(key,0L); }

    public Slot<T> peek(Key key) { return slots.get(key); }
    public Slot<T> take(Key key) { return slots.remove(key); }

    public Slot<T> override(Key key) {
        advance(key);
        return slots.remove(key);
    }

    public boolean cancel(Token token) {
        if (!isCurrent(token)) return false;
        override(token.key());
        return true;
    }

    public void clearPlayer(UUID player) {
        slots.keySet().removeIf(key -> key.player().equals(player));
        // Keep generations until server shutdown so late async callbacks stay invalid.
        generations.replaceAll((key, value) -> key.player().equals(player) ? value + 1 : value);
    }

    public void clear() { slots.clear(); generations.clear(); }
    private long advance(Key key) { return generations.merge(key, 1L, Long::sum); }
}
