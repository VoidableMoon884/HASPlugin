package de.vmoon.hasPlugin.game;

public enum GameState {
    IDLE,     // Kein Spiel läuft
    HIDING,   // Timer läuft, Seeker blind & gesperrt
    HUNTING,  // Timer abgelaufen, PvP an, Suche läuft
    ENDING    // Spiel wird gerade beendet (kurze Verzögerung)
}
