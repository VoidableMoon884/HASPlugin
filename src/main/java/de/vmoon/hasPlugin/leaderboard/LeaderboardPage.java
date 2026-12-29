package de.vmoon.hasPlugin.leaderboard;

public enum LeaderboardPage {
    WINS("\uD83C\uDFC6 Wins", "(seeker_wins + hider_wins)"),
    KILLS("\u2694\uFE0F Kills", "kills"),
    DEATHS("\uD83D\uDC80 Deaths", "deaths"),
    GAMES("\uD83C\uDFAE Games", "games_played"),
    PLAYTIME("\u23F1\uFE0F Playtime", "total_playtime_seconds");

    private final String title;
    private final String column;

    LeaderboardPage(String title, String column) {
        this.title  = title;
        this.column = column;
    }

    public String getTitle()  { return title; }

    /** Fester SQL-Ausdruck fuer den Wert dieser Seite. */
    public String getColumn() { return column; }

    public LeaderboardPage next() {
        LeaderboardPage[] vals = values();
        return vals[(ordinal() + 1) % vals.length];
    }

    public LeaderboardPage prev() {
        LeaderboardPage[] vals = values();
        return vals[(ordinal() + vals.length - 1) % vals.length];
    }
}
