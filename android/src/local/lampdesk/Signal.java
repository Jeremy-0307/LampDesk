package local.lampdesk;

/** Experimental carrier for the Xiaomi MJGJD01YL only. No radio access here. */
public final class Signal {
  public enum Key {
    PAIR(6, 0),
    TOGGLE(1, 0),
    BRIGHTER(4, 2),
    DIMMER(4, -2),
    COOLER(2, 2),
    WARMER(2, -2);
    final int code, step;

    Key(int code, int step) {
      this.code = code;
      this.step = step;
    }

    public static Key desktop(String input) {
      switch (input) {
        case "T":
          return TOGGLE;
        case "B+":
          return BRIGHTER;
        case "B-":
          return DIMMER;
        case "C+":
          return COOLER;
        case "C-":
          return WARMER;
        default:
          return null; // the Mac cannot change pairing
      }
    }
  }

  public static byte[] packet(int remote, int seq, Key key) {
    return packet(remote, seq, key, key.step);
  }

  static byte[] packet(int remote, int seq, Key key, int step) {
    if (Math.abs(step) > 15 || Integer.signum(step) != Integer.signum(key.step))
      throw new IllegalArgumentException("step");
    if (remote < 1 || remote > 0xffffff) throw new IllegalArgumentException("remote");
    byte[] b = {
      0x53,
      0x39,
      0x14,
      (byte) 0xdd,
      0x1c,
      0x49,
      0x34,
      0x12,
      (byte) (remote >> 16),
      (byte) (remote >> 8),
      (byte) remote,
      (byte) 255,
      (byte) seq,
      (byte) key.code,
      (byte) step,
      0,
      0
    };
    int crc = 0xfffe;
    for (int i = 0; i < 15; i++) {
      crc ^= (b[i] & 255) << 8;
      for (int j = 0; j < 8; j++) crc = ((crc << 1) ^ ((crc & 0x8000) == 0 ? 0 : 0x1021)) & 65535;
    }
    b[15] = (byte) (crc >> 8);
    b[16] = (byte) crc;
    return b;
  }

  // All data, including the BLE packet header, goes through the BLE data
  // whitener. Its starting state is a public function of the radio channel.
  static byte mask(int channel, int byteOffset) {
    int state = 64 | channel;
    int value = 0;
    for (int i = 0; i < (byteOffset + 1) * 8; i++) {
      int bit = state & 1;
      value = (value >>> 1) | (bit << 7);
      state = (state >>> 1) ^ (bit == 0 ? 0 : 0x44);
    }
    return (byte) value;
  }

  // Two of the four lamp frequencies have exact BLE data-channel matches.
  static final int[] CHANNELS = {1, 31}; // 2406, 2468 MHz
  // Unencrypted ATT write, then possible LL continuation positions.
  static final int[] ATT = {9, 2, 10, 6};
  // AUX_ADV_IND: LL header, ExtHdrLen, flags, optional AdvA / ADI,
  // and 18 bytes for AD length, service-data type and our 128-bit UUID.
  static final int[] ADV = {30, 24, 28, 33};
  static final int STRIDE = 24;
  // Radio headers and candidate channel offsets are fixed for each route.
  // Cache the public whitening patterns instead of recomputing them on every tap.
  static final byte[][] MASKS = new byte[2][STRIDE * 8];

  static {
    for (int r = 0; r < 2; r++)
      for (int i = 0; i < STRIDE * 8; i++) {
        int[] offsets = r == 0 ? ADV : ATT;
        MASKS[r][i] = mask(CHANNELS[(i / STRIDE) % 2], offsets[i / (2 * STRIDE)] + i);
      }
  }

  public static byte[] payload(int remote, int seq, Key key, boolean link, int limit) {
    return payload(remote, seq, key, key.step, link, limit);
  }

  static byte[] payload(int remote, int seq, Key key, int step, boolean link, int limit) {
    int pairs = Math.min(4, limit / (STRIDE * 2));
    if (pairs == 0) throw new IllegalArgumentException("Need 48 bytes");
    byte[] frame = packet(remote, seq, key, step);
    byte[] out = new byte[STRIDE * 2 * pairs];

    for (int pair = 0; pair < pairs; pair++) {
      for (int c = 0; c < 2; c++) {
        int start = (pair * 2 + c) * STRIDE;
        for (int i = 0; i < STRIDE; i++) {
          int lampByte = i < 7 ? 0x55 : (frame[i - 7] & 255);
          // Lamp bits go MSB first. BLE sends each byte LSB first.
          out[start + i] =
              (byte) ((Integer.reverse(lampByte) >>> 24) ^ MASKS[link ? 1 : 0][start + i]);
        }
      }
    }
    return out;
  }
}
