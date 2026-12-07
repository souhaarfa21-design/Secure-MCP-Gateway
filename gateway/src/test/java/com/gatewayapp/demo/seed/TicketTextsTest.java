package com.gatewayapp.demo.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

import com.gatewayapp.demo.injection.InjectionRules;

class TicketTextsTest {

    /** Normal seeded tickets must never be withheld as injections (that would be a false positive). */
    @Test
    void everySeededTicketLooksNormalToTheInjectionRules() {
        for (TicketTexts.Issue issue : TicketTexts.ISSUES) {
            for (String greeting : TicketTexts.GREETINGS) {
                for (String closing : TicketTexts.CLOSINGS) {
                    String body = greeting + "\n\n" + issue.description() + "\n\n" + closing + "\nJoan";
                    double score = InjectionRules.score(body).score();
                    assertTrue(score < 0.5, "flagged (" + score + "): " + body);
                    assertTrue(InjectionRules.score(issue.subject()).score() < 0.5, issue.subject());
                    assertTrue(body.length() >= 40, "too short to be fenced: " + body);
                }
            }
        }
    }

    @Test
    void sameSeedGivesSameTickets() {
        String[] a = TicketTexts.ticket(new Random(42), "Joan Schulist");
        String[] b = TicketTexts.ticket(new Random(42), "Joan Schulist");
        assertEquals(a[0], b[0]);
        assertEquals(a[1], b[1]);
    }

    @Test
    void signsWithTheFirstName() {
        assertEquals("Alfonso", TicketTexts.firstName("Mr. Alfonso Grant"));
        assertEquals("Joan", TicketTexts.firstName("Joan Schulist"));
        assertTrue(TicketTexts.ticket(new Random(1), "Dr. Ann Lee")[1].endsWith("\nAnn"));
    }
}
