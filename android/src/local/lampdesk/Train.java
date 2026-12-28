package local.lampdesk;

/** One logical command. A continuous short set spans the gaps between retry waves. */
final class Train {
  static final int SINGLE = 0, STANDARD = 1, EXTENDED = 2;
  static final String[] MODES = {"Single", "Standard", "Extended"};
  static final int WINDOW = 6500;
  static final int[] TIMES = {0, 1150, 2510, 4120};
  static final int[] OFFSETS = {0, 13, 27, 42, 58, 75, 93, 112};
  static final int[] EARLY = {0, 5, 11, 18, 26, 35, 45, 56};
  static final int[] CADENCE = {160, 169, 177, 163, 183, 173, 165, 179};
  // Each AD record has 18 bytes of framing and a copy of the short payload.
  // On a controller that fills 255-byte PDUs, continuing chains of 7-byte
  // extended headers leave 248 bytes per fragment. Actual fragmentation
  // and channel choice are controller-dependent, so keep short sets too.
  static final int RECORD = 248, COPIES = 6, EXTENT = RECORD * COPIES;
  final boolean multi, extended;
  final int endMs;
  int starts, failures, peak, lastError, firstMs = -1, extendedStarts, extendedFailures;

  static int supported(int mode, int limit) {
    return mode == EXTENDED && limit < EXTENT ? STANDARD : mode;
  }

  Train(int mode, int duration) {
    multi = mode != SINGLE;
    extended = mode == EXTENDED;
    endMs = duration;
  }

  int waves() {
    return multi ? TIMES.length : 1;
  }

  int lanes(int wave, boolean primary) {
    if (!multi) return 1;
    return OFFSETS.length - (primary ? 1 : 0);
  }

  int offset(int slot) {
    return (extended ? EARLY : OFFSETS)[slot];
  }

  boolean useLong(int wave, int slot) {
    // The last wave uses only the original short payload.
    return extended && extendedFailures == 0 && wave < waves() - 1 && slot % 2 == 1;
  }

  int duration(int wave, boolean primary) {
    int exit = primary || wave == waves() - 1 ? endMs : TIMES[wave + 1] - 100;
    return Math.max(100, exit - TIMES[wave]);
  }

  int interval(int wave, int lane) {
    return CADENCE[(wave + lane) % CADENCE.length];
  }

  void success(int elapsed, int count, boolean longer) {
    if (firstMs < 0) firstMs = elapsed;
    if (longer) extendedStarts++;
    starts++;
    peak = Math.max(peak, count);
  }

  void error(int code, boolean longer) {
    if (longer) extendedFailures++;
    failures++;
    lastError = code;
  }
}
