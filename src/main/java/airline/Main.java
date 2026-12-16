package airline;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console front-end for a booking desk. All times are UTC. */
public final class Main {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm");

    private final Airline airline;
    private final BufferedReader in;
    private final PrintStream out;

    Main(Airline airline, BufferedReader in, PrintStream out) {
        this.airline = airline;
        this.in = in;
        this.out = out;
    }

    /** Thrown when the input ends, for example with Ctrl+D or Ctrl+Z. */
    private static final class EndOfInput extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    void run() {
        Map<String, Runnable> desk = new LinkedHashMap<>();
        desk.put("Search flights", this::search);
        desk.put("Register passenger", this::register);
        desk.put("Book ticket", this::book);
        desk.put("Passenger details and tickets", this::tickets);
        desk.put("Change seat", this::changeSeat);
        desk.put("Cancel ticket", this::cancelTicket);
        desk.put("Manage flights", this::manageFlights);
        try {
            out.println("SkyLedger booking desk");
            menu("Main menu", desk, "Exit");
        } catch (EndOfInput e) {
            out.println();
        }
        out.println("Goodbye.");
    }

    private void manageFlights() {
        Map<String, Runnable> actions = new LinkedHashMap<>();
        actions.put("Schedule flight", this::schedule);
        actions.put("Reschedule flight", this::reschedule);
        actions.put("Cancel flight", this::cancelFlight);
        menu("Manage flights", actions, "Back");
    }

    private void menu(String title, Map<String, Runnable> actions, String exit) {
        List<String> names = List.copyOf(actions.keySet());
        while (true) {
            out.println("\n" + title);
            for (int i = 0; i < names.size(); i++) {
                out.println("  " + (i + 1) + ") " + names.get(i));
            }
            out.println("  0) " + exit);
            String choice = ask("Choice");
            if (choice.equals("0")) {
                return;
            }
            if (!choice.matches("[1-9]") || Integer.parseInt(choice) > names.size()) {
                out.println("Choose a number from 0 to " + names.size() + ".");
                continue;
            }
            try {
                actions.get(names.get(Integer.parseInt(choice) - 1)).run();
            } catch (BookingException e) {
                out.println("! " + e.getMessage());
            }
        }
    }

    private void search() {
        String from = ask("From (blank for any)");
        String to = ask("To (blank for any)");
        String date = ask("Date yyyy-mm-dd (blank for any)");
        List<Flight> found = airline.search(from, to, date.isEmpty() ? null : date(date));
        if (found.isEmpty()) {
            out.println("No flights found.");
        }
        for (Flight f : found) {
            out.printf("%-6s %s-%s  %s  %s  %d seats left%n", f.number(), f.from(), f.to(),
                    f.departs().format(TIME), money(f.fareCents()), airline.seatsLeft(f));
        }
    }

    private void register() {
        Passenger p = airline.register(ask("Full name"));
        out.println("Registered " + p.name() + " as " + p.id() + ".");
    }

    private void book() {
        Passenger passenger = airline.passenger(ask("Passenger number"));
        Flight flight = airline.flight(ask("Flight number"));
        airline.seatMap(flight.number()).forEach(out::println);
        String seat = ask("Seat");
        boolean reward = passenger.points() >= Airline.REWARD_POINTS
                && yes("Use " + Airline.REWARD_POINTS + " of " + passenger.points() + " points for half price?");
        if (yes("Charge " + money(airline.price(flight.number(), reward)) + "?")) {
            Ticket t = airline.book(passenger.id(), flight.number(), seat, reward);
            out.println("Booked " + t.code() + ", seat " + t.seat() + ". Points: " + airline.passenger(passenger.id()).points());
        }
    }

    private void tickets() {
        Passenger p = airline.passenger(ask("Passenger number"));
        out.println(p.name() + ", " + p.points() + " points");
        for (Ticket t : airline.ticketsOf(p.id())) {
            Flight f = airline.flight(t.flight());
            out.printf("%s  %-6s %s-%s  %s  seat %-3s  %s%s%n", t.code(), f.number(), f.from(), f.to(),
                    f.departs().format(TIME), t.seat(), money(t.paidCents()), t.cancelled() ? "  CANCELLED" : "");
        }
    }

    private void changeSeat() {
        Ticket t = airline.changeSeat(ask("Ticket code"), ask("New seat"));
        out.println(t.code() + " is now in seat " + t.seat() + ".");
    }

    private void cancelTicket() {
        String code = ask("Ticket code");
        if (yes("Refund " + money(airline.refundFor(code)) + " and cancel?")) {
            out.println("Cancelled. Refunded " + money(airline.cancelTicket(code)) + ".");
        }
    }

    private void schedule() {
        Flight f = airline.scheduleFlight(ask("Flight number"), ask("From"), ask("To"), time("Departure"),
                time("Arrival"), number("Rows of seats"), cents(ask("Fare")));
        out.println("Scheduled " + f.number() + " with " + f.seats() + " seats.");
    }

    private void reschedule() {
        Flight f = airline.rescheduleFlight(ask("Flight number"), time("New departure"), time("New arrival"));
        out.println(f.number() + " now departs " + f.departs().format(TIME) + ".");
    }

    private void cancelFlight() {
        Flight f = airline.flight(ask("Flight number"));
        if (yes("Cancel " + f.number() + " and refund every ticket?")) {
            out.println("Cancelled. Tickets refunded: " + airline.cancelFlight(f.number()).size());
        }
    }

    private String ask(String prompt) {
        out.print(prompt + ": ");
        out.flush();
        try {
            String line = in.readLine();
            if (line == null) {
                throw new EndOfInput();
            }
            return line.strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean yes(String question) {
        return ask(question + " (y/n)").equalsIgnoreCase("y");
    }

    private LocalDateTime time(String prompt) {
        try {
            return LocalDateTime.parse(ask(prompt + " UTC, yyyy-mm-dd hh:mm"), TIME);
        } catch (DateTimeParseException e) {
            throw new BookingException("Enter a time such as 2030-06-01 14:30.");
        }
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new BookingException("Enter a date such as 2030-06-01.");
        }
    }

    private int number(String prompt) {
        try {
            return Integer.parseInt(ask(prompt));
        } catch (NumberFormatException e) {
            throw new BookingException("Enter a whole number.");
        }
    }

    static long cents(String text) {
        try {
            return new BigDecimal(text).movePointRight(2).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            throw new BookingException("Enter an amount such as 250 or 250.50.");
        }
    }

    static String money(long cents) {
        return String.format("%,d.%02d", cents / 100, cents % 100);
    }

    public static void main(String[] args) {
        try (Journal journal = new Journal(Path.of(args.length > 0 ? args[0] : "airline.journal"))) {
            new Main(new Airline(journal, Clock.systemUTC()),
                    new BufferedReader(new InputStreamReader(System.in)), System.out).run();
        } catch (BookingException | IllegalStateException e) {
            System.err.println(e.getMessage());
        }
    }
}
