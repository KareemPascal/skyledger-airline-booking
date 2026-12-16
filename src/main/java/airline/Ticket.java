package airline;

public record Ticket(String code, String flight, String passenger, String seat,
                     long paidCents, int pointsSpent, int pointsEarned, boolean cancelled) {

    Ticket withSeat(String newSeat) {
        return new Ticket(code, flight, passenger, newSeat, paidCents, pointsSpent, pointsEarned, cancelled);
    }

    Ticket cancel() {
        return new Ticket(code, flight, passenger, seat, paidCents, pointsSpent, pointsEarned, true);
    }
}
