package er;

/**
 * The ER's live dashboard.
 * Runs on its own thread for the whole run: every second it clears the
 * terminal and prints a table of every patient and the stage they are at.
 * Reads patients while holding the ER's lock, so it never sees a patient
 * halfway through an update.
 */
public class Dashboard {
    private static final String CLEAR_SCREEN = "\033[H\033[2J";
    private static final String ROW_FORMAT = "%-45s| %-16s| %-14s| %-15s| %-19s| %-16s%n";

    private final ER er;

    public Dashboard(ER er) {
        this.er = er;
    }

    /*
     Runs in its own thread: redraws the table once a second,
     and ends the run once the ER is finished.
    */
    public void refreshEverySecond() {
        while (true) {
            boolean finished = er.isFinished();       // check first, so the last table shows everyone done
            String table = buildTable();             // reads patients while holding the lock
            System.out.print(CLEAR_SCREEN + table);  // prints after the lock is released
            System.out.flush();

            if (finished) {
                System.out.println();
                System.out.println(er.buildStatistics());
                System.exit(0);
            }

            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Builds the whole table as text. */
    private String buildTable() {
        StringBuilder table = new StringBuilder();
        table.append(String.format(ROW_FORMAT, "patient details", "awaiting Triage",
                "being Triaged", "in limbo", "being investigated", "final outcome"));
        table.append("-".repeat(135)).append("\n");

        synchronized (er) {
            for (Patient patient : er.getPatients()) {
                table.append(buildRow(patient));
            }
        }

        return table.toString();
    }
    /* Builds one patient's row. only the column for their current stage is filled in. */
    private String buildRow(Patient patient) {
        String details = patient.getId() + " " + patient.getName() + " "
                + patient.getDateOfBirth() + " " + patient.getCondition().getLabel();
        String times = "[" + patient.secondsInStage() + "/" + patient.totalSeconds() + "]";
        String wing = patient.getWing().toString();

        String awaitingTriage = "";
        String beingTriaged = "";
        String inLimbo = "";
        String beingInvestigated = "";
        String finalOutcome = "";

        switch (patient.getStage()) {
            case AWAITING_TRIAGE:
                awaitingTriage = times;
                break;
            case BEING_TRIAGED:
                beingTriaged = times;
                break;
            case IN_LIMBO:
                inLimbo = wing + " " + times;
                break;
            case BEING_INVESTIGATED:
                beingInvestigated = wing + " " + times;
                break;
            case DONE:
                finalOutcome = patient.totalSeconds() + " " + patient.getOutcome();
                break;
        }

        return String.format(ROW_FORMAT, details, awaitingTriage, beingTriaged,
                inLimbo, beingInvestigated, finalOutcome);
    }
}