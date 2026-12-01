package er;

import shared.MedicalCondition;
import shared.Outcome;
import shared.Wing;

/*
  One patient's record, kept by the ER.
  Stores who they are, where they are in their journey, and the times
  needed for the dashboard's [time in stage / total time] cells.
 */
public class Patient {
    private final String id;
    private final String name;
    private final String dateOfBirth;
    private final MedicalCondition condition;

    private Stage stage;
    private Outcome outcome;          // null until the patient is DONE
    private final long arrivalTime;   // when the ER first heard of them
    private long stageStartTime;      // when they entered their current stage
    private long finishTime;          // when they reached DONE

    public Patient(String id, String name, String dateOfBirth,
                   MedicalCondition condition, Stage firstStage) {
        this.id = id;
        this.name = name;
        this.dateOfBirth = dateOfBirth;
        this.condition = condition;
        this.stage = firstStage;
        this.arrivalTime = System.currentTimeMillis();
        this.stageStartTime = arrivalTime; // for tracking time spent in stage
    }

    /* Moves the patient to a new stage and restarts the stage timer. */
    public void setStage(Stage newStage) {
        this.stage = newStage;
        stageStartTime = System.currentTimeMillis();
        if (newStage == Stage.DONE) finishTime = stageStartTime;
    }

    /* Seconds spent in the current stage */
    public long secondsInStage() {
        return (System.currentTimeMillis() - stageStartTime) / 1000;
    }

    /* Seconds since arrival; stops counting once the patient is DONE. */
    public long totalSeconds() {
        long end = (stage == Stage.DONE) ? finishTime : System.currentTimeMillis();
        return (end - arrivalTime) / 1000;
    }

    public void setOutcome(Outcome outcome) { this.outcome = outcome; }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getDateOfBirth() { return dateOfBirth; }
    public MedicalCondition getCondition() { return condition; }
    public Wing getWing() { return condition.getWing(); }
    public Stage getStage() { return stage; }
    public Outcome getOutcome() { return outcome; }
}