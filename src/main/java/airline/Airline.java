package airline;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The booking rules.
 *
 * <p>Every command works the same way: check the rules, write one event to the
 * journal, then apply it. Starting the program applies the stored events again
 * through the same {@link #apply}, so the state after a restart cannot differ.
 */
public final class Airline {

    public static final int REWARD_POINTS = 500;
    private static final int REWARD_PERCENT = 50;
    private static final Duration FULL_REFUND_NOTICE = Duration.ofHours(24);
    private static final int MAX_ROWS = 60;

    private final Journal journal;
    private final Clock clock;
    private final Map<String, Flight> flights = new TreeMap<>();
    private final Map<String, Passenger> passengers = new TreeMap<>();
    private final Map<String, Ticket> tickets = new TreeMap<>();

    public Airline(Journal journal, Clock clock) {
        this.journal = journal;
        this.clock = clock;
        journal.load().forEach(this::apply);
    }

    // Flights

    public Flight scheduleFlight(String number, String from, String to, LocalDateTime departs,
                                 LocalDateTime arrives, int rows, long fareCents) {
        String code = number.strip().toUpperCase();
        String origin = airport(from);
        String destination = airport(to);
        require(code.matches("[A-Z]{2}[0-9]{1,4}"), "Flight numbers look like SK101.");
        require(!flights.containsKey(code), "Flight " + code + " already exists.");
        require(!origin.equals(destination), "Origin and destination must differ.");
        require(rows >= 1 && rows <= MAX_ROWS, "An aircraft has 1 to " + MAX_ROWS + " rows.");
        require(fareCents > 0, "The fare must be above zero.");
        checkTimes(departs, arrives);
        record(new Event.FlightScheduled(code, origin, destination, departs, arrives, rows, fareCents));
        return flights.get(code);
    }

    public Flight rescheduleFlight(String number, LocalDateTime departs, LocalDateTime arrives) {
        Flight flight = upcoming(number);
        checkTimes(departs, arrives);
        record(new Event.FlightRescheduled(flight.number(), departs, arrives));
        return flights.get(flight.number());
    }

    /** Cancels the flight and refunds every ticket in full. Returns the tickets affected. */
    public List<Ticket> cancelFlight(String number) {
        Flight flight = upcoming(number);
        List<Ticket> affected = activeTickets(flight.number());
        record(new Event.FlightCancelled(flight.number()));
        return affected;
    }

    /** Flights still to depart. An empty airport matches all, a null date matches any day. */
    public List<Flight> search(String from, String to, LocalDate date) {
        String origin = from.strip().toUpperCase();
        String destination = to.strip().toUpperCase();
        return flights.values().stream()
                .filter(f -> !f.cancelled() && f.departs().isAfter(now()))
                .filter(f -> origin.isEmpty() || f.from().equals(origin))
                .filter(f -> destination.isEmpty() || f.to().equals(destination))
                .filter(f -> date == null || f.departs().toLocalDate().equals(date))
                .sorted(java.util.Comparator.comparing(Flight::departs))
                .toList();
    }

    public int seatsLeft(Flight flight) {
        return flight.seats() - activeTickets(flight.number()).size();
    }

    /** One line per row, with X for a taken seat. */
    public List<String> seatMap(String number) {
        Flight flight = flight(number);
        TreeSet<String> taken = new TreeSet<>(activeTickets(flight.number()).stream().map(Ticket::seat).toList());
        List<String> map = new ArrayList<>();
        for (int row = 1; row <= flight.rows(); row++) {
            StringBuilder line = new StringBuilder(String.format("%2d ", row));
            for (char letter : Flight.LETTERS.toCharArray()) {
                line.append(letter == 'D' ? "  " : " ").append(taken.contains(row + "" + letter) ? 'X' : letter);
            }
            map.add(line.toString());
        }
        return map;
    }

    // Passengers

    public Passenger register(String name) {
        String clean = name.strip();
        require(!clean.isEmpty() && clean.length() <= 80 && clean.chars().noneMatch(Character::isISOControl),
                "Enter a name of up to 80 characters.");
        String id = "P" + (1001 + passengers.size());
        record(new Event.PassengerRegistered(id, clean));
        return passengers.get(id);
    }

    public Passenger passenger(String id) {
        Passenger found = passengers.get(id.strip().toUpperCase());
        require(found != null, "No passenger has that number.");
        return found;
    }

    // Tickets

    public long price(String flightNumber, boolean useReward) {
        long fare = flight(flightNumber).fareCents();
        return useReward ? fare - fare * REWARD_PERCENT / 100 : fare;
    }

    /** Books a seat. A reward costs 500 points and halves the price. */
    public Ticket book(String passengerId, String flightNumber, String seat, boolean useReward) {
        Passenger passenger = passenger(passengerId);
        Flight flight = upcoming(flightNumber);
        String place = freeSeat(flight, seat);
        require(activeTickets(flight.number()).stream().noneMatch(t -> t.passenger().equals(passenger.id())),
                passenger.name() + " is already on this flight.");
        require(!useReward || passenger.points() >= REWARD_POINTS,
                "A reward needs " + REWARD_POINTS + " points. " + passenger.name() + " has " + passenger.points() + ".");
        long paid = price(flight.number(), useReward);
        String code = String.format("T%05d", tickets.size() + 1);
        record(new Event.TicketBooked(code, flight.number(), passenger.id(), place, paid,
                useReward ? REWARD_POINTS : 0, Math.toIntExact(paid / 100)));
        return tickets.get(code);
    }

    public Ticket changeSeat(String code, String seat) {
        Ticket ticket = activeTicket(code);
        Flight flight = upcoming(ticket.flight());
        record(new Event.SeatChanged(ticket.code(), freeSeat(flight, seat)));
        return tickets.get(ticket.code());
    }

    /** Full refund with 24 hours' notice, half after that, none once departed. */
    public long refundFor(String code) {
        Ticket ticket = activeTicket(code);
        Flight flight = upcoming(ticket.flight());
        boolean early = !now().plus(FULL_REFUND_NOTICE).isAfter(flight.departs());
        return early ? ticket.paidCents() : ticket.paidCents() / 2;
    }

    public long cancelTicket(String code) {
        long refund = refundFor(code);
        record(new Event.TicketCancelled(activeTicket(code).code(), refund));
        return refund;
    }

    public List<Ticket> ticketsOf(String passengerId) {
        String id = passenger(passengerId).id();
        return tickets.values().stream().filter(t -> t.passenger().equals(id)).toList();
    }

    public Flight flight(String number) {
        Flight found = flights.get(number.strip().toUpperCase());
        require(found != null, "There is no flight with that number.");
        return found;
    }

    // Events

    private void record(Event event) {
        journal.append(event);
        apply(event);
    }

    /** The only place that changes state. It must not check rules: the event already happened. */
    private void apply(Event event) {
        if (event instanceof Event.FlightScheduled e) {
            flights.put(e.flight(), new Flight(e.flight(), e.from(), e.to(), e.departs(), e.arrives(),
                    e.rows(), e.fareCents(), false));
        } else if (event instanceof Event.FlightRescheduled e) {
            flights.computeIfPresent(e.flight(), (k, f) -> new Flight(f.number(), f.from(), f.to(),
                    e.departs(), e.arrives(), f.rows(), f.fareCents(), false));
        } else if (event instanceof Event.FlightCancelled e) {
            activeTickets(e.flight()).forEach(this::release);
            flights.computeIfPresent(e.flight(), (k, f) -> new Flight(f.number(), f.from(), f.to(),
                    f.departs(), f.arrives(), f.rows(), f.fareCents(), true));
        } else if (event instanceof Event.PassengerRegistered e) {
            passengers.put(e.passenger(), new Passenger(e.passenger(), e.name(), 0));
        } else if (event instanceof Event.TicketBooked e) {
            tickets.put(e.ticket(), new Ticket(e.ticket(), e.flight(), e.passenger(), e.seat(),
                    e.paidCents(), e.pointsSpent(), e.pointsEarned(), false));
            addPoints(e.passenger(), e.pointsEarned() - e.pointsSpent());
        } else if (event instanceof Event.SeatChanged e) {
            tickets.computeIfPresent(e.ticket(), (k, t) -> t.withSeat(e.seat()));
        } else if (event instanceof Event.TicketCancelled e) {
            release(tickets.get(e.ticket()));
        }
    }

    /** Frees the seat, returns points spent and takes back points earned. */
    private void release(Ticket ticket) {
        tickets.put(ticket.code(), ticket.cancel());
        addPoints(ticket.passenger(), ticket.pointsSpent() - ticket.pointsEarned());
    }

    private void addPoints(String id, int change) {
        // May go below zero if points from a cancelled ticket were already spent.
        passengers.computeIfPresent(id, (k, p) -> new Passenger(p.id(), p.name(), p.points() + change));
    }

    // Checks

    private List<Ticket> activeTickets(String flight) {
        return tickets.values().stream().filter(t -> !t.cancelled() && t.flight().equals(flight)).toList();
    }

    private Ticket activeTicket(String code) {
        Ticket ticket = tickets.get(code.strip().toUpperCase());
        require(ticket != null && !ticket.cancelled(), "There is no active ticket with that code.");
        return ticket;
    }

    private Flight upcoming(String number) {
        Flight flight = flight(number);
        require(!flight.cancelled(), "Flight " + flight.number() + " was cancelled.");
        require(flight.departs().isAfter(now()), "Flight " + flight.number() + " has already departed.");
        return flight;
    }

    private String freeSeat(Flight flight, String seat) {
        String place = seat.strip().toUpperCase();
        require(flight.hasSeat(place), "Seats on this flight run from 1A to " + flight.rows() + "F.");
        require(activeTickets(flight.number()).stream().noneMatch(t -> t.seat().equals(place)),
                "Seat " + place + " is taken.");
        return place;
    }

    private void checkTimes(LocalDateTime departs, LocalDateTime arrives) {
        require(departs.isAfter(now()), "The departure must be in the future.");
        require(arrives.isAfter(departs), "The flight arrives before it departs. Enter both times in UTC.");
    }

    private static String airport(String text) {
        String code = text.strip().toUpperCase();
        require(code.matches("[A-Z]{3}"), "Airports are three-letter codes such as CAI.");
        return code;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new BookingException(message);
        }
    }
}
