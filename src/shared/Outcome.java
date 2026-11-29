package shared;

/*
  The three possible endings to a patient's ER journey.
*/
public enum Outcome {
    HOME,         // discharged home
    OBSERVATION,  // moved to the 24-hour observation unit
    WARD          // admitted to a hospital ward
}