package shared;

/*
  The two ER wings a patient can be placed in, with each wing's
  number of cubicles from the brief.
*/
public enum Wing {
    MAJORS(5),
    MINORS(10);

    private final int cubicles;

    Wing(int cubicles) { this.cubicles = cubicles; }

    public int getCubicles() { return cubicles; }
}