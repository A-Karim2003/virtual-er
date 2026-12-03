package reception;

import shared.MedicalCondition;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.Socket;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

public class Reception {
    private static final int TRIAGE_PORT = 5051;

    public static void main(String[] args) {
        if (args.length > 1) {
            System.out.println("Usage: java -cp out reception.Reception [patients-file]");
            return;
        }

        try (BufferedReader input = openInput(args);
             Socket triageSocket = new Socket("localhost", TRIAGE_PORT);
             PrintWriter toTriage = new PrintWriter(triageSocket.getOutputStream(), true)) {

            if (args.length == 0)
                System.out.println("Type one patient per line: \"Name\", \"yyyy-mm-dd\", \"Condition\"." +
                                   "Type END to finish.");

            String line;
            while ((line = input.readLine()) != null) {
                if (line.trim().equalsIgnoreCase("END")) break;

                String message = toPatientMessage(line);

                if (message == null) System.out.println("Skipped invalid line: " + line);
                 else {
                    toTriage.println(message);
                    System.out.println("Sent: " + line);
                }
            }

            toTriage.println("END");
            System.out.println("All patients sent");

        } catch (FileNotFoundException e) {
            System.out.println("Could not find file: " + args[0]);
        } catch (ConnectException e) {
            System.out.println("Could not reach Triage: is it running?");
        } catch (IOException e) {
            System.out.println("Reception error: " + e.getMessage());
        }
    }

    /** Reads from the file if one was given, otherwise from the keyboard. */
    private static BufferedReader openInput(String[] args) throws FileNotFoundException {
        if (args.length == 1) {
            return new BufferedReader(new FileReader(args[0]));
        }

        // for typing from the keyboard
        return new BufferedReader(new InputStreamReader(System.in));
    }

    /*
      "John Smith", "2001-10-13", "Head Injury"  ->  PATIENT|John Smith|2001-10-13|Head Injury
      Returns null if the line is not valid.
     */
    private static String toPatientMessage(String line) {
        String[] fields = line.split(",");
        if (fields.length != 3) return null;

        String name = removeQuotes(fields[0]);
        String dateOfBirth = removeQuotes(fields[1]);
        String conditionText = removeQuotes(fields[2]);

        if (name == null || dateOfBirth == null || conditionText == null) return null;

        MedicalCondition condition = MedicalCondition.fromLabel(conditionText);
        if (name.isEmpty() || !isValidDate(dateOfBirth) || condition == null) return null;

        return "PATIENT|" + name + "|" + dateOfBirth + "|" + condition.getLabel();
    }

    private static String removeQuotes(String field) {
        String trimmed = field.trim();
        if (trimmed.length() < 2 || !trimmed.startsWith("\"") || !trimmed.endsWith("\"")) return null;
        return trimmed.substring(1, trimmed.length() - 1).trim();
    }

    private static boolean isValidDate(String text) {
        try {
            return !LocalDate.parse(text).isAfter(LocalDate.now());
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}