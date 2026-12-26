package com.wallgo.tv.rules;

/** The chosen option for every {@link Rule}. */
public final class RuleSet {
    private final int[] choice = new int[Rule.values().length];

    public RuleSet() {
        reset();
    }

    public RuleSet(RuleSet other) {
        System.arraycopy(other.choice, 0, choice, 0, choice.length);
    }

    public void reset() {
        for (Rule rule : Rule.values()) choice[rule.ordinal()] = rule.defaultChoice;
    }

    public int get(Rule rule) {
        return choice[rule.ordinal()];
    }

    public boolean is(Rule rule, int option) {
        return get(rule) == option;
    }

    /** Out-of-range values, such as a saved option that no longer exists, fall back to the default. */
    public RuleSet set(Rule rule, int option) {
        boolean valid = option >= 0 && option < rule.choices.length;
        choice[rule.ordinal()] = valid ? option : rule.defaultChoice;
        return this;
    }

    public void cycle(Rule rule, int by) {
        int n = rule.choices.length;
        set(rule, ((get(rule) + by) % n + n) % n);
    }

    public boolean isDefault(Rule rule) {
        return get(rule) == rule.defaultChoice;
    }

    /** Milliseconds per turn, or 0 when the timer is off. */
    public long turnMillis() {
        long[] options = {45000, 60000, 120000, 0, 90000};
        return options[get(Rule.TIMER)];
    }
}
