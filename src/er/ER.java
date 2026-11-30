package er;

import shared.MedicalCondition;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The ER server: the hospital's control room.
 * Accepts connections from Triage and Ambulances, gives each client its
 * own thread, and keeps the record of every patient in the department.
 * All changes to patients go through this class's synchronized methods.
 */
public class ER {
    public static final int PORT = 5050;

    private final Map<String, Patient> patients = new LinkedHashMap<>();
    private int nextIdNumber = 1;

    public static void main(String[] args) {
        new ER().start();
    }

    /** Accepts clients forever, starting one thread per client. */
    private void start() {
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("ER open on port " + PORT);

            while (true) {
                Socket clientSocket = serverSocket.accept();   // waits for a client
                new Thread(() -> handleClient(clientSocket)).start();
            }
        } catch (IOException e) {
            System.out.println("ER server error: " + e.getMessage());
        }
    }

    /* Runs in its own thread: reads one client's messages and replies to each. */
    private void handleClient(Socket clientSocket) {
        try (clientSocket;
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(clientSocket.getInputStream()));

             PrintWriter writer = new PrintWriter(clientSocket.getOutputStream(), true)) {

            String line;
            while ((line = reader.readLine()) != null) {   // null = client disconnected
                writer.println(handleMessage(line));
            }
        } catch (IOException e) {
            System.out.println("Client connection error: " + e.getMessage());
        }
    }

    /* Works out what a message means and returns the reply to send back. */
    private String handleMessage(String line) {
        String[] parts = line.split("\\|");

        switch (parts[0]) {
            case "AMBULANCE":
                return handleAmbulance(parts);
            default:
                return "ERROR|Unknown message";
        }
    }

    // Ambulance skips first 2 stages
    /* AMBULANCE|name|dob|condition  ->  OK|id, DUPLICATE or ERROR|reason */
    private String handleAmbulance(String[] parts) {
        if (parts.length != 4) return "ERROR|Expected name, date of birth and condition";

        MedicalCondition condition = MedicalCondition.fromLabel(parts[3]);
        if (condition == null) return "ERROR|Unknown condition";

        // Temporary first stage: Stage 5 will place them in a wing properly
        String id = registerPatient(parts[1], parts[2], condition, Stage.IN_LIMBO);
        return (id == null) ? "DUPLICATE" : "OK|" + id;
    }

    /*
      Adds a new patient and gives them a unique ID.
      Returns null if the same person (name + date of birth) is already
      in the system, so the second booking is ignored.
     */
    private synchronized String registerPatient(String name, String dateOfBirth,
                                                MedicalCondition condition, Stage firstStage) {
        for (Patient p : patients.values()) {
            boolean isSamePerson = p.getName().equals(name) && p.getDateOfBirth().equals(dateOfBirth);
            if (isSamePerson && p.getStage() != Stage.DONE) return null;
        }

        String id = "P" + nextIdNumber++;
        patients.put(id, new Patient(id, name, dateOfBirth, condition, firstStage));
        System.out.println("Registered " + id + ": " + name);   // temporary, until the dashboard exists
        return id;
    }
}