import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/**
 * Writes a fake payment file. The same rows and seed always give the same file.
 *
 *   java tools/GeneratePayments.java [rows] [output] [seed]
 *
 * Out of every 1,000 rows, 5 have a bad recipient, 5 are over the limit and 5 repeat
 * the row before them.
 */
public class GeneratePayments {

    public static void main(String[] args) throws IOException {
        int rows = args.length > 0 ? Integer.parseInt(args[0]) : 10_000;
        Path output = Path.of(args.length > 1 ? args[1] : "data/payments-" + rows + ".csv");
        Random random = new Random(args.length > 2 ? Long.parseLong(args[2]) : 42);

        if (output.getParent() != null) {
            Files.createDirectories(output.getParent());
        }
        try (var out = new PrintWriter(Files.newBufferedWriter(output))) {
            out.print("recipient,amount\n");
            String previous = null;
            for (int i = 0; i < rows; i++) {
                String recipient = "2637%08d".formatted(10_000_000 + i); // unique, so repeats are only on purpose
                BigDecimal amount = BigDecimal.valueOf(500 + random.nextInt(49_501), 2); // 5.00 to 500.00
                String row = switch (i % 200) {
                    case 50 -> "000" + i + "," + amount;
                    case 100 -> recipient + "," + amount.add(new BigDecimal("5000.00"));
                    case 150 -> previous;
                    default -> recipient + "," + amount;
                };
                out.print(row + "\n");
                previous = row;
            }
        }
        System.out.println("Wrote " + rows + " payments to " + output);
    }
}
