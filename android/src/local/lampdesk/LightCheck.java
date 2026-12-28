package local.lampdesk;

import java.util.Arrays;

/** The light sensor gives indirect evidence. An unchanged reading may be inconclusive. */
final class LightCheck {
  static final int COUNT = 10;
  static final int WINDOW = Train.WINDOW + 650;
  static final int SETTLE = 1300;
  private final int[] delays = new int[COUNT];
  final boolean compare;
  final int selected;
  int finished, hits;
  private int since = -1;
  float baseline;
  boolean lighter;

  LightCheck(int mode, boolean compare) {
    this.selected = mode;
    this.compare = compare;
  }

  // ABBA blocks give both modes turns in both directions. Each gets five samples.
  private int mode(int i) {
    if (!compare) return selected;
    return i % 4 == 0 || i % 4 == 3 ? Train.EXTENDED : Train.STANDARD;
  }

  int mode() {
    return mode(finished);
  }

  void begin(float lux) {
    baseline = lux;
    lighter = (finished % 2) == 1;
    since = -1;
  }

  boolean observed(float value, int elapsed) {
    float change = (value - baseline) * (lighter ? 1 : -1);
    boolean moved = change >= Math.max(2f, 0.04f * baseline);
    if (!moved) since = -1;
    else if (since < 0) since = elapsed;
    return since >= 0 && elapsed - since >= 260;
  }

  void record(boolean moved) {
    if (moved && since >= 0) {
      delays[finished] = since;
      hits++;
    }
    finished++;
  }

  private String line(int mode) {
    int[] a = new int[COUNT];
    int n = 0, total = 0;
    for (int i = 0; i < finished; i++)
      if (mode(i) == mode) {
        total++;
        if (delays[i] > 0) a[n++] = delays[i];
      }
    String count = Train.MODES[mode] + "   " + n + "/" + total;
    if (n == 0) return count + " · no clear changes";
    Arrays.sort(a, 0, n);
    int mid = (a[n / 2] + a[(n - 1) / 2]) / 2;
    return count + " · median " + mid + " ms · max " + a[n - 1] + " ms";
  }

  String summary() {
    return compare ? line(Train.EXTENDED) + "\n" + line(Train.STANDARD) : line(selected);
  }
}
