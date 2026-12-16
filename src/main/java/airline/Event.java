package airline;

import java.time.LocalDateTime;
import java.util.List;

/** Something that happened. The journal of these is the only stored data. */
public sealed interface Event {

    record FlightScheduled(String flight, String from, String to, LocalDateTime departs, LocalDateTime arrives,
                           int rows, long fareCents) implements Event {
    }

    record FlightRescheduled(String flight, LocalDateTime departs, LocalDateTime arrives) implements Event {
    }

    record FlightCancelled(String flight) implements Event {
    }

    record PassengerRegistered(String passenger, String name) implements Event {
    }

    record TicketBooked(String ticket, String flight, String passenger, String seat,
                        long paidCents, int pointsSpent, int pointsEarned) implements Event {
    }

    record SeatChanged(String ticket, String seat) implements Event {
    }

    record TicketCancelled(String ticket, long refundCents) implements Event {
    }

    /** One journal line: the event type, then its fields, separated by tabs. */
    default String encode() {
        List<Object> fields;
        if (this instanceof FlightScheduled e) {
            fields = List.of("scheduled", e.flight, e.from, e.to, e.departs, e.arrives, e.rows, e.fareCents);
        } else if (this instanceof FlightRescheduled e) {
            fields = List.of("rescheduled", e.flight, e.departs, e.arrives);
        } else if (this instanceof FlightCancelled e) {
            fields = List.of("flight-cancelled", e.flight);
        } else if (this instanceof PassengerRegistered e) {
            fields = List.of("registered", e.passenger, e.name);
        } else if (this instanceof TicketBooked e) {
            fields = List.of("booked", e.ticket, e.flight, e.passenger, e.seat, e.paidCents, e.pointsSpent, e.pointsEarned);
        } else if (this instanceof SeatChanged e) {
            fields = List.of("seat-changed", e.ticket, e.seat);
        } else if (this instanceof TicketCancelled e) {
            fields = List.of("ticket-cancelled", e.ticket, e.refundCents);
        } else {
            throw new IllegalStateException("Unknown event " + this);
        }
        return String.join("\t", fields.stream().map(String::valueOf).toList());
    }

    static Event decode(String line) {
        String[] f = line.split("\t", -1);
        return switch (f[0]) {
            case "scheduled" -> new FlightScheduled(f[1], f[2], f[3], LocalDateTime.parse(f[4]),
                    LocalDateTime.parse(f[5]), Integer.parseInt(f[6]), Long.parseLong(f[7]));
            case "rescheduled" -> new FlightRescheduled(f[1], LocalDateTime.parse(f[2]), LocalDateTime.parse(f[3]));
            case "flight-cancelled" -> new FlightCancelled(f[1]);
            case "registered" -> new PassengerRegistered(f[1], f[2]);
            case "booked" -> new TicketBooked(f[1], f[2], f[3], f[4], Long.parseLong(f[5]),
                    Integer.parseInt(f[6]), Integer.parseInt(f[7]));
            case "seat-changed" -> new SeatChanged(f[1], f[2]);
            case "ticket-cancelled" -> new TicketCancelled(f[1], Long.parseLong(f[2]));
            default -> throw new IllegalArgumentException("Unknown event type " + f[0]);
        };
    }
}
