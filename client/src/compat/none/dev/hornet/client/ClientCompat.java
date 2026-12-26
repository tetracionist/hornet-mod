package dev.hornet.client;

/** Minecraft versions before 26.1: the status display has not been written for them yet. */
final class ClientCompat {
    private ClientCompat() {
    }

    /** Returns whether this version has the status display. */
    static boolean start() {
        return false;
    }
}
