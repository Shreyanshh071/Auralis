package com.auralis.music.studio.mixer

/** Rebuild the native graph only for a change of routing or effect order. */
class MixerEngine {
    @Volatile var active = false
        private set
    val effects by lazy {
        if (MixerNative.loaded) FxKind.parseAll(MixerNative.builtins()) else emptyList()
    }
    private var previous: MixerState? = null

    fun apply(state: MixerState) {
        if (!state.enabled && previous == null || !MixerNative.loaded) return
        val all = state.buses + state.master
        val old = previous
        val rebuild = old == null || old.enabled != state.enabled || old.buses.size != state.buses.size ||
            all.any { bus ->
                val before = old.bus(bus.id)
                before == null || before.songIn != bus.songIn || before.focus != bus.focus ||
                    before.sendMask != bus.sendMask ||
                    before.slots.map { it.uid to it.kind } != bus.slots.map { it.uid to it.kind }
            }
        if (rebuild) MixerNative.begin()
        for (bus in all) {
            MixerNative.busControl(bus.id, bus.gainDb, bus.pan, bus.mute, bus.solo)
            if (!bus.isMaster) for (id in 0..MixerNative.Master) {
                MixerNative.sendLevel(bus.id, id, bus.sends[id] ?: 0f)
            }
            if (rebuild) MixerNative.bus(bus.id, bus.songIn, bus.focus.native, bus.sendMask, bus.isMaster)
            for (slot in bus.slots) {
                val kind = effects.find { it.key == slot.kind } ?: continue
                val values = kind.fit(slot.values).toFloatArray()
                if (rebuild) MixerNative.slot(bus.id, slot.uid, kind.key, "", emptyArray(), 0, values)
                else MixerNative.params(slot.uid, values)
            }
        }
        if (rebuild) MixerNative.commit(state.enabled)
        for (bus in all) for (slot in bus.slots) MixerNative.bypass(slot.uid, slot.bypass)
        previous = state
        active = state.enabled
    }
}
