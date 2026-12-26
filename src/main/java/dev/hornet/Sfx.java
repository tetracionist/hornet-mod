package dev.hornet;

/** The vanilla sounds her moves use, by id so the list survives Minecraft renaming its constants. */
enum Sfx {
    SILK("block.wool.place"),
    PARRY("item.shield.block"),
    CLOAK("entity.phantom.flap"),
    SOAR("entity.firework_rocket.launch"),
    THROW("item.trident.throw"),
    SLASH("entity.player.attack.sweep"),
    CRIT("entity.player.attack.crit"),
    STRIKE("entity.player.attack.strong"),
    MEND("block.beacon.power_select"),
    LINE("entity.fishing_bobber.throw"),
    RUNE("block.amethyst_block.break"),
    NAIL("block.amethyst_block.chime"),
    NOTE("block.note_block.harp"),
    // Only heard with her own model, where the skeleton underneath is kept silent.
    HURT("entity.generic.hurt"),
    DEATH("entity.generic.death");

    final String id;

    Sfx(String id) {
        this.id = id;
    }
}
