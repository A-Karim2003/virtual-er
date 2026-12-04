package ambulance;

import shared.MedicalCondition;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ConnectException;
import java.net.Socket;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/* An ambulance bringing one patient straight to the ER, skipping triage. */
public class Ambulance {
    private static final int ER_PORT = 5050;

    public static void main(String[] args) {
        if (args.length != 3) {
            System.out.println("Usage: java -cp out ambulance.Ambulance \"Full Name\" \"yyyy-mm-dd\" \"Condition\"");
            return;
        }

        String name = args[0].trim();
        String dateOfBirth = args[1].trim();
        MedicalCondition condition = MedicalCondition.fromLabel(args[2]);

        if (name.isEmpty()) {
            System.out.println("Error: name cannot be empty");
            return;
        }
        if (!isValidDate(dateOfBirth)) {
            System.out.println("Error: date of birth must be a real past date in yyyy-mm-dd format");
            return;
        }
        if (condition == null) {
            System.out.println("Error: condition must be Chest Pain, Head Injury, Ankle Sprain or Fever");
            return;
        }

        sendToER(name, dateOfBirth, condition);
    }

    /* True if the input is a real date in yyyy-mm-dd format and not in the future. */
    private static boolean isValidDate(String dateOfBirthText) {
        try {
            LocalDate date = LocalDate.parse(dateOfBirthText);
            if (date.isAfter(LocalDate.now())) return false;

            return true;

        } catch (DateTimeParseException e) {
            return false;
        }
    }

    /** Sends one AMBULANCE message to the ER and prints what the ER replies. */
    private static void sendToER(String name, String dateOfBirth, MedicalCondition condition) {
        try (Socket socket = new Socket("localhost", ER_PORT);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(socket.getInputStream()));
             PrintWriter writer = new PrintWriter(socket.getOutputStream(), true)) {

            writer.println("AMBULANCE|" + name + "|" + dateOfBirth + "|" + condition.getLabel());
            String reply = reader.readLine();   // waits for the ER's answer

            if (reply == null) {
                System.out.println("The ER closed the connection without replying");
            } else if (reply.startsWith("OK|")) {
                System.out.println("Accepted: " + name + " is patient " + reply.substring(3));
            } else if (reply.equals("DUPLICATE")) {
                System.out.println("Ignored: " + name + " is already in the ER");
            } else if (reply.equals("CLOSED")) {
                System.out.println("Refused: the ER has closed");
            } else {
                System.out.println("ER replied: " + reply);
            }
        } catch (ConnectException e) {
            System.out.println("Could not reach the ER");
        } catch (IOException e) {
            System.out.println("Connection error: " + e.getMessage());
        }
    }
}


/*
java -cp out ambulance.Ambulance "Tom Reed" "1960-01-20" "Head Injury"
java -cp out ambulance.Ambulance "Tom Reed" "1960-01-20" "Head Injury"
java -cp out ambulance.Ambulance "Kate Bell" "1985-05-05" "Broken Arm"
*/