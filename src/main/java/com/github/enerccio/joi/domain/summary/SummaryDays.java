package com.github.enerccio.joi.domain.summary;

import com.github.enerccio.joi.domain.collections.SummaryType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

/**
 * The times a summary covers. Her day runs from the day boundary to the next one (4:00 to 4:00: a late night counts as
 * the day before). Where a week, a month and a year begin is the {@link StoryClock}'s: on the calendar, or counted from the start of a story. Pure: it
 * knows only the boundary, the zone and the clock.
 */
public final class SummaryDays {

    /** A time a summary covers: {@code from} (inclusive) to {@code to} (exclusive). */
    public record Span(SummaryType type, Instant from, Instant to) {

        /** Whether the other span lies inside this one. */
        public boolean contains(Instant otherFrom, Instant otherTo) {
            return !otherFrom.isBefore(from) && !otherTo.isAfter(to);
        }
    }

    private final LocalTime boundary;
    private final ZoneId zone;

    private final StoryClock clock;

    /** Her days on the calendar. */
    public SummaryDays(LocalTime boundary, ZoneId zone) {
        this(boundary, zone, StoryClock.CALENDAR);
    }

    public SummaryDays(LocalTime boundary, ZoneId zone, StoryClock clock) {
        this.boundary = boundary;
        this.zone = zone;
        this.clock = clock;
    }

    /** How her time is counted and said. */
    public StoryClock clock() {
        return clock;
    }

    public ZoneId zone() {
        return zone;
    }

    /** The date of her day the moment belongs to (03:00 on the 21st is still the 20th with a boundary of 4:00). */
    public LocalDate dateOf(Instant moment) {
        return dateOf(moment, boundary, zone);
    }

    /** A moment of the last days in words ("Saturday 12:05 PM", "Day 12, 12:05"). */
    public String brief(Instant moment) {
        return clock.brief(moment.atZone(zone), dateOf(moment));
    }

    /** From one such moment to another, in words. */
    public String brief(Instant from, Instant to) {
        return clock.briefSpan(from.atZone(zone), dateOf(from), to.atZone(zone), dateOf(to));
    }

    /** The date of the day that begins at the boundary and has the moment in it. */
    public static LocalDate dateOf(Instant moment, LocalTime boundary, ZoneId zone) {
        LocalDateTime local = LocalDateTime.ofInstant(moment, zone);
        return local.minusHours(boundary.getHour()).minusMinutes(boundary.getMinute()).toLocalDate();
    }

    /** When the day of the date began. */
    public Instant start(LocalDate date) {
        return date.atTime(boundary).atZone(zone).toInstant();
    }

    /** The span of the type the moment belongs to. */
    public Span spanOf(SummaryType type, Instant moment) {
        LocalDate first = clock.first(type, dateOf(moment));
        LocalDate next = clock.next(type, first);
        return new Span(type, start(first), start(next));
    }

    /** The span right after it. */
    public Span next(Span span) {
        return spanOf(span.type(), span.to());
    }

    /** The last date a span covers (its end is the start of the day after). */
    public LocalDate lastDate(Span span) {
        return dateOf(span.to().minusMillis(1));
    }

    /**
     * The earliest moment the summary of a span that ended may be made: the time of day on the date the span ended, but
     * never before it ended.
     */
    public Instant runAt(Instant spanEnd, LocalTime time) {
        Instant at = LocalDate.ofInstant(spanEnd, zone).atTime(time).atZone(zone).toInstant();
        return at.isAfter(spanEnd) ? at : spanEnd;
    }
}
