package local.lampdesk;

import static local.lampdesk.Signal.Key;

import java.util.ArrayDeque;

/** Serializes logical commands. Duplicate radio copies always share one sequence number. */
final class Burst {
  static final int MIN_GAP = 420;
  static final int POWER_GAP = 850;
  static final int PAIR_GAP = 14000;
  static final int MAX_BUFFER = 5;

  static class Action {
    final Key key;
    final int step;

    Action(Key key, int step) {
      this.key = key;
      this.step = step;
    }
  }

  private final ArrayDeque<Action> queue = new ArrayDeque<>();
  long nextAt;

  boolean offer(Key key) {
    Action last = queue.peekLast();
    // Combine rapid steps of the same kind into a single turn of the dial.
    if (last != null && key == last.key && key.step != 0 && Math.abs(last.step + key.step) <= 14) {
      queue.removeLast();
      queue.addLast(new Action(key, last.step + key.step));
      return true;
    }
    if (queue.size() >= MAX_BUFFER || (last != null && key == Key.TOGGLE && key == last.key))
      return false;
    queue.addLast(new Action(key, key.step));
    return true;
  }

  Action take(long now) {
    if (queue.isEmpty() || now < nextAt) return null;
    Action a = queue.removeFirst();
    nextAt = now + (a.key == Key.PAIR ? PAIR_GAP : a.key == Key.TOGGLE ? POWER_GAP : MIN_GAP);
    return a;
  }

  int pending() {
    return queue.size();
  }

  void clear() {
    queue.clear();
    nextAt = 0;
  }
}
