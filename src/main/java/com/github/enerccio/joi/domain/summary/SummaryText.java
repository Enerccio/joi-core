package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.collections.SummaryType;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The words about a time a summary covers, for her prompt and for the events: the same summary always reads the same
 * (it never depends on the clock), so the prompt the model's cache keeps does not change by itself. Pure.
 */
public final class SummaryText {

    /**
     * A summary as the prompt shows it. A {@code group} is no stored summary: it is what a model wrote of a few summaries of a time
     * too long to be read at once, on the way to the summary of the whole time ({@link #stretch}).
     */
    public record Entry(SummaryType type, boolean partial, Instant from, Instant to, String text, boolean group) {

        public Entry(SummaryType type, boolean partial, Instant from, Instant to, String text) {
            this(type, partial, from, to, text, false);
        }
    }

    private final SummaryDays days;

    public SummaryText(SummaryDays days) {
        this.days = days;
    }

    /** The time a summary covers, in words: a day, a part of a day with its times, a week, a month, a year. */
    public String period(SummaryType type, boolean partial, Instant from, Instant to) {
        if (type == SummaryType.ROLLING || partial && type == SummaryType.DAY) {
            return span(from, to.minusMillis(1));
        }
        return days.clock().period(type, days.dateOf(from), days.dateOf(to.minusMillis(1)));
    }

    /**
     * Any stretch of time, for a part of a longer summary that is put together from parts: with the times when it is within a day,
     * else from the first day to the last.
     */
    public String stretch(Instant from, Instant to) {
        LocalDate first = days.dateOf(from);
        LocalDate last = days.dateOf(to.minusMillis(1));
        if (first.equals(last)) {
            return span(from, to.minusMillis(1));
        }
        return days.clock().dates(first, last);
    }

    /** One moment, as a day and a time. */
    public String moment(Instant moment) {
        return days.clock().moment(moment.atZone(days.zone()), days.dateOf(moment));
    }

    /** From one moment to another, with the times; the date once when it is the same day. */
    public String span(Instant from, Instant to) {
        return days.clock().span(from.atZone(days.zone()), days.dateOf(from), to.atZone(days.zone()), days.dateOf(to));
    }

    /** What a time is called: a part of a day, a day, a week... */
    public static String name(SummaryType type, boolean partial) {
        return switch (type) {
            case ROLLING -> "an earlier part of the conversation";
            case DAY -> partial ? "the conversation so far" : "the day";
            case WEEK -> "the week";
            case MONTH -> "the month";
            case YEAR -> "the year";
        };
    }

    /** The summaries, oldest first, each with the time it covers on a line before it. */
    public String list(List<Entry> entries) {
        StringBuilder out = new StringBuilder();
        for (Entry entry : entries) {
            if (entry.text() == null || entry.text().isBlank()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append("\n\n");
            }
            out.append('[').append(label(entry)).append("]\n").append(entry.text().strip());
        }
        return out.toString();
    }

    private String label(Entry entry) {
        if (entry.group()) {
            return "Part of the time: " + stretch(entry.from(), entry.to());
        }
        String kind = switch (entry.type()) {
            case WEEK -> "Week";
            case MONTH -> "Month";
            case YEAR -> "Year";
            default -> entry.partial() ? "Part of a day" : "Day";
        };
        return kind + ": " + period(entry.type(), entry.partial(), entry.from(), entry.to());
    }
}
