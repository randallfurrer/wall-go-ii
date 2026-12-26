package com.wallgo.tv.rules;

/** Fixed rulebook entries have one choice. Only the clock can be changed. */
public enum Rule {
    TIMER("Turn timer", "The clock starts after placement. On timeout, finish with a random wall. If you haven't moved, the game takes a random legal step first.",
            "45 seconds", "60 seconds", "2 minutes", "Off", "90 seconds"),
    TWO("2 players", "A coin flip decides who places and moves first. Player 1 starts with rounds at B2 and F6, Player 2 at F2 and B6. Place two squares each on empty cells.",
            "First, second, second, first"),
    THREE("3 players", "Each player places a square and a round in either order. Player 1 moves first.",
            "1, 2, 3, 3, 2, 1"),
    FOUR("4 players", "We extend the three-player setup to four. Each player places a square and a round in either order. Player 1 moves first.",
            "1, 2, 3, 4, 4, 3, 2, 1"),
    SQUARE("Square piece", "Move one or two spaces in one direction. You cannot cross walls, pass pieces or land on them. The board edge is a wall.",
            "Straight only"),
    ROUND("Round piece", "Move one space, then optionally turn 90 degrees for a second step. Either clear route to a diagonal works. Stopping after one step is an app default.",
            "One step or a bend"),
    WALL("Building", "Move first, then place a wall on any free side of the square you reached. You cannot stay put.",
            "One wall per move"),
    BREAK("Wall breaker", "With three or four players, each player may cross and remove one wall once per game. The landing cell must be empty. Two players get no breakers.",
            "Only on the path you take"),
    SKIP("Boxed pieces", "Pick a piece that can move, including by breaking a wall. If none can move, skip without building. If nobody can move, the game ends.",
            "Skip if no move"),
    END("Separation", "Play ends as soon as no territory contains different players, even with breakers left. Empty and mixed areas score zero.",
            "Count exclusive squares"),
    TIE("Equal totals", "Compare the largest single territories of the tied leaders. If those also tie, the game is a draw.",
            "Largest territory wins");

    public final String title;
    public final int defaultChoice = 0;
    public final String note;
    public final String[] choices;

    Rule(String title, String note, String... choices) {
        this.title = title;
        this.note = note;
        this.choices = choices;
    }
}
