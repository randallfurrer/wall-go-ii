package com.wallgo.tv.ui;

import android.content.Context;
import android.content.SharedPreferences;

import com.wallgo.tv.rules.Rule;
import com.wallgo.tv.rules.RuleSet;

/** Remembers the chosen rules between launches. */
final class RulePrefs {
    private final SharedPreferences prefs;

    RulePrefs(Context context) {
        prefs = context.getSharedPreferences("rules", Context.MODE_PRIVATE);
    }

    RuleSet load() {
        RuleSet rules = new RuleSet();
        for (Rule r : Rule.values()) rules.set(r, prefs.getInt(r.name(), r.defaultChoice));
        return rules;
    }

    /** Saves only changed rules, so a later change to a default reaches everyone who left it alone. */
    void save(RuleSet rules) {
        SharedPreferences.Editor editor = prefs.edit().clear();
        for (Rule r : Rule.values()) if (!rules.isDefault(r)) editor.putInt(r.name(), rules.get(r));
        editor.apply();
    }
}
