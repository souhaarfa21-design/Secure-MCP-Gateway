package com.gatewayapp.demo.seed;

import java.util.List;
import java.util.Random;

/**
 * Realistic English support tickets for the seeder (replaces the Latin "lorem ipsum" text).
 *
 * A ticket = one issue (subject + description) wrapped in a random greeting and closing,
 * so 200 customers get varied but readable tickets. Everything is picked with the seeder's
 * fixed Random, so every laptop still gets exactly the same data.
 *
 * These texts must look like NORMAL customer requests: DataSeederTextsTest checks that none
 * of them trips the injection filter's local rules (no SQL, no talking to the AI, etc.).
 */
final class TicketTexts {

    record Issue(String subject, String description) {}

    static final List<Issue> ISSUES = List.of(
            new Issue("Cannot log in to my account",
                    "Since this morning the login page says my password is wrong, even after I reset it twice. "
                            + "I need access today to prepare a report for my manager."),
            new Issue("Invoice amount looks wrong",
                    "My last invoice is higher than usual. I did not add any new users this month, "
                            + "so I think we were charged twice for the same seats."),
            new Issue("Export to Excel does nothing",
                    "When I click the Export button on the reports page, nothing happens. "
                            + "I tried in Chrome and Firefox and the result is the same."),
            new Issue("How do I add a new team member?",
                    "We hired two new people this week. Could you explain how to invite them "
                            + "and give them read-only access to our projects?"),
            new Issue("Request to upgrade our plan",
                    "Our team is growing and we need more storage. Please tell me what changes if we move "
                            + "to the next plan and whether the price is prorated."),
            new Issue("Please cancel my subscription",
                    "We are closing the project at the end of the month. Please cancel the subscription "
                            + "and confirm that we will not be charged again."),
            new Issue("App is very slow since the update",
                    "Since last Tuesday's update the dashboard takes almost a minute to load. "
                            + "Before that it opened in a few seconds."),
            new Issue("Password reset email never arrives",
                    "I asked for a password reset three times but no message arrived, "
                            + "not even in my spam folder. Can you check on your side?"),
            new Issue("Mobile app crashes on startup",
                    "The mobile app closes right after the splash screen on my phone. "
                            + "I reinstalled it and restarted the phone, but it still crashes."),
            new Issue("Need a copy of last year's invoices",
                    "Our accountant needs all invoices from last year for the annual audit. "
                            + "Could you send them as PDF files?"),
            new Issue("Two-factor authentication problem",
                    "I changed my phone and now I cannot receive the verification codes. "
                            + "How can I move two-factor authentication to my new phone?"),
            new Issue("Data missing after import",
                    "I imported a CSV file with 500 rows yesterday, but only 320 appear in the list. "
                            + "No error message was shown during the import."),
            new Issue("Question about data storage location",
                    "Our legal team asks in which country our data is stored and whether you can "
                            + "sign a data processing agreement with us."),
            new Issue("Notifications stopped working",
                    "We no longer receive notifications when a task is assigned to us. "
                            + "The setting is still switched on in our profile."),
            new Issue("Change the billing address",
                    "Our company moved to a new office. Please update the billing address "
                            + "on our next invoices. I can send the new details if needed."),
            new Issue("Error 500 when saving a form",
                    "When I save the customer form I get the message \"Error 500, something went wrong\". "
                            + "It started today and happens every time."),
            new Issue("Feature request: dark mode",
                    "Several people in our team work late and would love a dark mode. "
                            + "Is this something you are planning to add?"),
            new Issue("Refund for duplicate payment",
                    "Our card was charged twice on the same day for the same invoice. "
                            + "Please refund the second payment to the same card."),
            new Issue("Calendar sync is not working",
                    "Events created in the app no longer appear in our shared calendar. "
                            + "We reconnected the calendar but nothing changed."),
            new Issue("How to download a backup of our data?",
                    "Before our yearly review we would like a full backup of our projects. "
                            + "Is there a way to download everything at once?"),
            new Issue("Account locked after failed logins",
                    "My colleague typed the wrong password several times and now the account is locked. "
                            + "How long does the lock last, and can you unlock it sooner?"),
            new Issue("Trial period extension",
                    "We are still evaluating the product with our team. "
                            + "Would it be possible to extend our free trial by two weeks?"),
            new Issue("Report shows wrong dates",
                    "The monthly report shows dates one day earlier than the real ones. "
                            + "I think the time zone may be set incorrectly."),
            new Issue("Cannot upload large files",
                    "Uploads of files larger than 20 MB stop at 90 percent and then fail. "
                            + "Smaller files work without any problem."),
            new Issue("Thank you for the quick help",
                    "I just wanted to say thank you to your team for solving our login problem so quickly. "
                            + "Everything works fine now.")
    );

    static final List<String> GREETINGS = List.of(
            "Hello,", "Hi,", "Good morning,", "Dear support team,", "Hello support,");

    static final List<String> CLOSINGS = List.of(
            "Thank you in advance.", "Thanks for your help.", "Best regards.",
            "I look forward to your answer.", "Kind regards and thank you.");

    private TicketTexts() {
    }

    /** Builds {subject, body} for one ticket, signed with the customer's first name. */
    static String[] ticket(Random random, String customerName) {
        Issue issue = ISSUES.get(random.nextInt(ISSUES.size()));
        String greeting = GREETINGS.get(random.nextInt(GREETINGS.size()));
        String closing = CLOSINGS.get(random.nextInt(CLOSINGS.size()));
        String body = greeting + "\n\n" + issue.description() + "\n\n" + closing + "\n" + firstName(customerName);
        return new String[] {issue.subject(), body};
    }

    /** "Mr. Alfonso Grant" → "Alfonso"; "Joan Schulist" → "Joan". */
    static String firstName(String fullName) {
        for (String part : fullName.trim().split("\\s+")) {
            if (!part.endsWith(".")) {
                return part;
            }
        }
        return fullName.trim();
    }
}
