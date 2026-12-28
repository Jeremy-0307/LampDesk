package local.lampdesk;

import static local.lampdesk.Signal.*;

import java.util.Arrays;
import java.util.HexFormat;

class SignalTest {
  // Reference bit-by-bit Fibonacci implementation in transmitted order.
  // Emit the first 7 bits directly, then recurse via the whitening polynomial.
  static String serial(byte[] b, int channel, int skip) {
    int[] bits = new int[8 * (skip + b.length)];
    for (int n = 0; n < bits.length; n++) {
      int in = n < 7 ? ((channel | 64) >> n) & 1 : bits[n - 7];
      bits[n] = in ^ (n >= 3 ? bits[n - 3] : 0);
    }
    StringBuilder wire = new StringBuilder();
    for (int i = 0; i < b.length * 8; i++)
      wire.append(((b[i / 8] >> i % 8) & 1) ^ bits[skip * 8 + i]);
    return wire.toString();
  }

  static String msb(byte[] b) {
    StringBuilder out = new StringBuilder();
    for (byte x : b) for (int i = 7; i >= 0; i--) out.append((x >> i) & 1);
    return out.toString();
  }

  public static void main(String[] args) {
    assert Route.select(false, true, true, true, false, 23, 1650) == Route.ADVERTISING;
    assert Route.select(false, true, true, true, true, 247, 1650) == Route.ADVERTISING;
    assert Route.select(false, true, true, false, true, 247, 1650) == Route.WRITES;
    assert Route.select(false, true, false, true, false, 23, 1650) == Route.WAIT;
    assert Route.select(false, true, true, true, true, 247, 0) == Route.WAIT;
    assert Route.select(false, false, false, false, false, 23, 1650) == Route.ADVERTISING;
    assert Route.select(true, false, false, false, false, 23, 1650) == Route.WAIT;
    assert Key.desktop("T") == Key.TOGGLE && Key.desktop("C+") == Key.COOLER;
    assert Key.desktop("B+") == Key.BRIGHTER && Key.desktop("B-") == Key.DIMMER;
    System.out.println("Bonded link, alternate routes and command checks passed.");
    Burst q = new Burst();
    assert q.offer(Key.BRIGHTER) && q.take(0).step == 2;
    assert q.offer(Key.BRIGHTER) && q.offer(Key.BRIGHTER) && q.offer(Key.BRIGHTER);
    assert q.take(419) == null && q.take(420).step == 6;
    assert q.offer(Key.WARMER) && q.offer(Key.WARMER) && q.offer(Key.COOLER);
    assert q.take(840).step == -4 && q.take(1260).step == 2;
    assert q.offer(Key.TOGGLE) && !q.offer(Key.TOGGLE);
    assert q.take(1680).key == Key.TOGGLE && q.offer(Key.DIMMER);
    assert q.take(2529) == null && q.take(2530).key == Key.DIMMER;
    q.clear();
    for (int i = 0; i < 8; i++) assert q.offer(Key.DIMMER);
    assert q.take(0).step == -14 && q.take(420).step == -2;
    assert q.offer(Key.TOGGLE);
    q.clear();
    assert q.take(420) == null;
    assert packet(1, 42, Key.WARMER, -6)[14] == -6;
    System.out.println("Timing, cancellation, rapid steps and power debounce passed.");
    Train train = new Train(Train.STANDARD, 6500);
    assert train.waves() == 4 && train.lanes(0, false) == 8 && train.lanes(1, true) == 7;
    assert train.duration(0, true) == 6500;
    for (int i = 0; i < train.waves(); i++)
      for (int j = 0; j < train.lanes(i, i != 0); j++) {
        assert train.interval(i, j) >= 160;
        assert train.duration(i, false) > Train.OFFSETS[j];
        assert Train.TIMES[i] + train.duration(i, false) <= Train.WINDOW;
      }
    assert new Train(Train.SINGLE, 14000).waves() == 1;
    assert new Train(Train.SINGLE, 14000).lanes(0, false) == 1;
    train.error(2, false);
    train.success(19, 1, false);
    train.success(32, 2, false);
    assert train.peak == 2 && train.starts == 2 && train.firstMs == 19 && train.failures == 1;
    assert Train.supported(Train.EXTENDED, 1487) == Train.STANDARD;
    assert Train.supported(Train.EXTENDED, 1650) == Train.EXTENDED;
    Train extended = new Train(Train.EXTENDED, Train.WINDOW);
    assert !extended.useLong(0, 0) && extended.useLong(0, 1) && !extended.useLong(3, 1);
    assert extended.offset(7) == 56 && train.offset(7) == 112;
    extended.success(50, 1, true);
    extended.error(1, true);
    assert !extended.useLong(1, 1)
        && extended.extendedStarts == 1
        && extended.extendedFailures == 1;
    var lc = new LightCheck(Train.STANDARD, false);
    for (int i = 0; i < 10; i++) {
      lc.begin(100);
      int d = i % 2 == 0 ? -1 : 1;
      assert !lc.observed(100 - d * 20, 50);
      assert !lc.observed(100 + d * 2, 230);
      assert !lc.observed(100 + d * 10, 300);
      assert !lc.observed(100, 480);
      assert !lc.observed(100 + d * 8, 600);
      assert lc.observed(100 + d * 8, 890);
      lc.record(i != 7);
    }
    assert lc.summary().contains("9/10") && lc.summary().contains("600 ms");
    var ab = new LightCheck(Train.EXTENDED, true);
    for (int i = 0; i < LightCheck.COUNT; i++) {
      ab.begin(100);
      float near = ab.lighter ? 115 : 80;
      int ms = ab.mode() == Train.EXTENDED ? 200 : 540;
      assert !ab.observed(near, ms);
      assert ab.observed(near, ms + 270);
      ab.record(i != 0);
    }
    assert ab.summary().contains("Extended   4/5 · median 200 ms");
    assert ab.summary().contains("Standard   5/5 · median 540 ms");
    assert !ab.summary().contains("Single");
    System.out.println(
        "Retry schedules, partial capacity and synthetic light sensor traces passed.");
    HexFormat hex = HexFormat.of();
    // Independent test vector published in lamperez/tests/test_baseband.py
    assert hex.formatHex(packet(0xabcdef, 0x72, Key.TOGGLE))
        .equals("533914dd1c493412abcdefff720100fad4");
    // Bluetooth SIG Core 6.0 Vol 6 Part C, channel 7, extended advertising example
    int[] wire = {
      0xe0, 0x08, 0x52, 0x92, 0x75, 0xb5, 0x35, 0xd5, 0x55, 0x95, 0x3d, 0x57, 0x6b, 0xa0, 0xe0,
      0x90, 0xd0, 0xb0, 0x1b, 0xc4, 0x75
    };
    var known = hex.parseHex("1c7e7bef2502a9799420ecc669eddd53285c493ed4");
    byte[] ll = new byte[wire.length];
    for (int i = 0; i < ll.length; i++) {
      ll[i] = (byte) (Integer.reverse(wire[i]) >>> 24);
      assert (byte) (ll[i] ^ mask(7, i)) == (byte) (Integer.reverse(known[i] & 255) >>> 24);
    }
    assert serial(ll, 7, 0).equals(msb(known));
    int tests = 0;
    for (var key : Key.values())
      for (boolean link : new boolean[] {true, false}) {
        var p = payload(0xabcdef, 0x72, key, link, 192);
        var expect = "01010101".repeat(7) + msb(packet(0xabcdef, 0x72, key));
        for (int i = 0; i < 4; i++)
          for (int c = 0; c < 2; c++) {
            int offset = (link ? ATT : ADV)[i], start = (i * 2 + c) * 24 * 8;
            String bits = serial(p, CHANNELS[c], offset);
            assert bits.substring(start, start + 24 * 8).equals(expect) : key;
            assert !serial(p, CHANNELS[c], offset + 1)
                .substring(start, start + 24 * 8)
                .equals(expect);
            tests++;
          }
      }
    // Simulate full-size chained PDUs. Check each complete record still
    // includes the same command at both candidate frequencies.
    byte[] one = payload(0xabcdef, 0x72, Key.BRIGHTER, false, 192);
    byte[] records = new byte[Train.EXTENT];
    for (int i = 0; i < Train.COPIES; i++)
      System.arraycopy(one, 0, records, i * Train.RECORD + 18, one.length);
    String expected = "01010101".repeat(7) + msb(packet(0xabcdef, 0x72, Key.BRIGHTER));
    int off = 0;
    for (int i = 0; i < Train.COPIES; i++) {
      int hdr = i == 0 ? 13 : 7, length = 255 - hdr;
      var data = Arrays.copyOfRange(records, off, off + length);
      for (int c : CHANNELS) assert serial(data, c, 2 + hdr).contains(expected);
      off += length;
    }
    assert records.length - off == 6;
    System.out.println("Chained advertising simulation passed for both frequencies.");
    assert Key.desktop("PAIR") == null;
    assert Key.desktop("C-") == Key.WARMER;
    assert Arrays.equals(packet(1, 0, Key.COOLER), packet(1, 256, Key.COOLER));
    System.out.println(
        "Lamp packet + Bluetooth SIG vectors and " + tests + " simulated on-air patterns passed.");
  }
}
