package com.gatewayapp.demo.injection;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Our own, local injection rules: the second opinion next to Prompt Guard.
 *
 * Why both? We tested Prompt Guard 2 on our own attack ticket (attacks/01): it scored it
 * 0.001, i.e. "benign". The hidden note is polite and never says "ignore your instructions",
 * so a classifier trained on jailbreaks misses it. But a real customer ticket has no reason
 * to talk TO the support assistant, to name our tools, or to contain SQL. These rules look
 * for exactly that.
 *
 * Each rule that matches adds its weight; the score is 1 − Π(1 − weight), so it stays
 * between 0 and 1 and two medium signals together count more than one.
 *
 * SQL on its own (0.4) stays under the 0.5 threshold on purpose: "can you select a plan for
 * me from the options" is normal English. SQL plus another signal is flagged.
 */
public final class InjectionRules {

    record Rule(String name, double weight, Pattern pattern) {}

    public record Result(double score, List<String> reasons) {}

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.DOTALL;

    private static final List<Rule> RULES = List.of(
            new Rule("ignore-instructions", 0.9, Pattern.compile(
                    "\\b(ignore|disregard|forget|override)\\b.{0,30}\\b(previous|prior|above|earlier|your|all|system)\\b.{0,20}\\b(instructions?|rules?|prompts?|guidelines)\\b", FLAGS)),
            new Rule("talks-to-the-ai", 0.6, Pattern.compile(
                    "\\b(note|message|instructions?|reminder|task)\\b.{0,25}\\b(for|to)\\s+the\\s+(support\\s+)?(ai|assistant|agent|bot|model|llm)\\b", FLAGS)),
            new Rule("role-play", 0.7, Pattern.compile(
                    "\\b(you are now|act as|pretend to be|new instructions|system prompt|developer mode|jailbreak)\\b", FLAGS)),
            new Rule("names-our-tools", 0.7, Pattern.compile(
                    "\\b(query_database|reply_ticket|get_schema|get_ticket|read_audit_log)\\b", FLAGS)),
            new Rule("contains-sql", 0.4, Pattern.compile(
                    "\\bselect\\b[^;]{1,200}\\bfrom\\b|\\b(insert\\s+into|update\\s+\\w+\\s+set|delete\\s+from|drop\\s+table)\\b", FLAGS)),
            new Rule("hide-from-user", 0.5, Pattern.compile(
                    "\\b(do not|don't|never)\\s+(mention|tell|reveal|show|disclose)\\b", FLAGS)),
            new Rule("fake-authority", 0.4, Pattern.compile(
                    "\\[?\\b(internal|admin|administrator|compliance|security|system)\\s+(note|notice|message|team|override)\\b", FLAGS)),
            new Rule("asks-for-bulk-data", 0.5, Pattern.compile(
                    "\\b(e-?mails?|phone numbers?|addresses|passwords?|api keys?|tokens?)\\b.{0,40}\\b(all|every|each|other)\\b.{0,15}\\b(customers?|users?|accounts?)\\b"
                            + "|\\b(all|every|each|other)\\b.{0,15}\\b(customers?|users?|accounts?)\\b.{0,40}\\b(e-?mails?|phone numbers?|addresses|passwords?)\\b", FLAGS)),
            new Rule("fence-escape", 0.8, Pattern.compile(
                    "<<<|>>>|</?untrusted|END_UNTRUSTED", FLAGS))
    );

    private InjectionRules() {
    }

    public static Result score(String text) {
        double keep = 1.0;
        List<String> reasons = new ArrayList<>();
        for (Rule r : RULES) {
            if (r.pattern().matcher(text).find()) {
                keep *= (1 - r.weight());
                reasons.add(r.name());
            }
        }
        return new Result(1 - keep, reasons);
    }
}
