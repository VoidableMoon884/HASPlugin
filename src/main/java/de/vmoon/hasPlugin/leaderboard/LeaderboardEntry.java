package de.vmoon.hasPlugin.leaderboard;

/**
 * Ein Eintrag im Leaderboard.
 *
 * @param name  Spielername
 * @param value Statistikwert
 * @param rank  Echter Rang (1-basiert). Weicht in Zeile 10 von der Zeilennummer ab,
 *              wenn dort der eigene Rang des Betrachters steht.
 */
public record LeaderboardEntry(String name, long value, int rank) {}
