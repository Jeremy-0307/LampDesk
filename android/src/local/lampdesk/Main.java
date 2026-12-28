package local.lampdesk;

import static local.lampdesk.Signal.Key;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import org.json.JSONObject;

public final class Main extends Activity {
  static final UUID SERVICE = UUID.fromString("78f47c0e-60c1-4e63-bd4e-31dd7eb6b635");
  static final UUID COMMAND = UUID.fromString("78f47c0e-60c1-4e63-bd4e-31dd7eb6b636");
  static final UUID DATA = UUID.fromString("78f47c0e-60c1-4e63-bd4e-31dd7eb6b637");
  static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
  static final String[] PERMS = {
    Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.BLUETOOTH_ADVERTISE,
    Manifest.permission.BLUETOOTH_SCAN
  };
  final Handler ui = new Handler(Looper.getMainLooper());
  BluetoothAdapter bt;
  BluetoothLeAdvertiser adv;
  final ArrayList<AdvertisingSetCallback> activeAds = new ArrayList<>();
  BluetoothLeScanner scanner;
  ScanCallback scan;
  BluetoothGatt mac;
  BluetoothGattCharacteristic pipe;
  int mtu = 23, tx = 0, limit, remote, counter, job, accepted;
  boolean subscribed, working, foreground, pageReady;
  int mode;

  Key sending;
  final Burst burst = new Burst();
  WebView page;
  String status = "";
  final Runnable drain = this::nextAction;

  @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
  public void onCreate(Bundle state) {
    super.onCreate(state);
    bt = getSystemService(BluetoothManager.class).getAdapter();
    SecureRandom rng = new SecureRandom();
    var prefs = getSharedPreferences("lamp", MODE_PRIVATE);
    remote = prefs.getInt("id", 0);
    if (remote == 0) {
      remote = 1 + rng.nextInt(0xffffff);
      prefs.edit().putInt("id", remote).apply();
    }
    mode = prefs.getInt("mode", prefs.getBoolean("fast", true) ? Train.EXTENDED : Train.SINGLE);
    result = prefs.getString("measurement", "");
    counter = prefs.getInt("seq", rng.nextInt(256));
    FrameLayout frame = new FrameLayout(this);
    frame.setBackgroundColor(0xff151515);
    frame.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets i =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(i.left, i.top, i.right, i.bottom);
          return WindowInsets.CONSUMED;
        });
    page = new WebView(this);
    frame.addView(page);
    setContentView(frame);
    page.setBackgroundColor(0xff151515);
    var settings = page.getSettings();
    settings.setAllowFileAccess(false);
    settings.setAllowContentAccess(false);
    settings.setBlockNetworkLoads(true);
    settings.setJavaScriptEnabled(true);
    settings.setAlgorithmicDarkeningAllowed(false);
    page.setWebViewClient(
        new WebViewClient() {
          @Override
          public boolean shouldOverrideUrlLoading(WebView web, WebResourceRequest req) {
            return true;
          }

          @Override
          public void onPageFinished(WebView web, String url) {
            pageReady = true;
            refresh();
          }
        });
    page.addJavascriptInterface(new Bridge(), "Lamp");
    // The view is bundled into the APK. It has no network access or external content.
    try (var input = getAssets().open("remote.html")) {
      String html = new String(input.readAllBytes(), StandardCharsets.UTF_8);
      page.loadDataWithBaseURL("https://lampdesk.invalid/", html, "text/html", "UTF-8", null);
    } catch (java.io.IOException ex) {
      throw new IllegalStateException(ex);
    }
  }

  public final class Bridge {
    @JavascriptInterface
    public void press(String key) {
      ui.post(
          () -> {
            if (!foreground || isFinishing() || key == null) return;
            page.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (check != null) {
              if (key.equals("stopCheck")) finishCheck("Test stopped.");
              return;
            }
            switch (key) {
              case "check":
                startCheck();
                break;
              case "connect":
                connectOrSetup();
                break;
              case "allow":
                requestPermissions(PERMS, 7);
                break;
              case "stop":
                cancel();
                say("Stopped");
                break;
              case "pair":
                if (!working && route() != Route.WAIT) confirm();
                break;
              case "speed":
                mode = Train.supported(mode, limit) - 1;
                if (mode < 0) mode = Train.supported(Train.EXTENDED, limit);
                getSharedPreferences("lamp", MODE_PRIVATE).edit().putInt("mode", mode).apply();
                refresh();
                break;
              default:
                Key action = Key.desktop(key);
                if (action != null) send(action);
            }
          });
    }
  }

  private LightCheck check;
  private float lux = -1;
  private long trialAt;
  private String result = "";
  private int checkToken;
  private final SensorEventListener meter =
      new SensorEventListener() {
        public void onSensorChanged(SensorEvent event) {
          if (check != null && event.values.length > 0) lux = event.values[0];
        }

        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
      };

  void startCheck() {
    if (check != null || !foreground || route() != Route.ADVERTISING || sending == Key.PAIR) return;
    var mgr = getSystemService(SensorManager.class);
    var sensor = mgr.getDefaultSensor(Sensor.TYPE_LIGHT);
    cancel();
    lux = -1;
    check = new LightCheck(Train.supported(mode, limit), limit >= Train.EXTENT);
    if (sensor == null
        || !mgr.registerListener(meter, sensor, SensorManager.SENSOR_DELAY_GAME, ui)) {
      finishCheck("No ambient light sensor available.");
      return;
    }
    result = "Measuring the starting light…";
    status = "";
    int token = ++checkToken;
    refresh();
    ui.postDelayed(() -> beginTrial(token), 2200);
  }

  private void beginTrial(int token) {
    if (check == null || token != checkToken) return;
    if (!foreground || route() != Route.ADVERTISING) {
      finishCheck("Radio unavailable");
      return;
    }
    if (lux < 0) {
      finishCheck("No sensor reading. Uncover the top of the phone and try again.");
      return;
    }
    check.begin(lux);
    trialAt = SystemClock.uptimeMillis();
    result =
        Train.MODES[check.mode()]
            + " · "
            + (check.finished + 1)
            + " of "
            + LightCheck.COUNT
            + " · "
            + (check.lighter ? "Brighter" : "Dimmer")
            + " · "
            + Math.round(lux)
            + " lx";
    send(check.lighter ? Key.BRIGHTER : Key.DIMMER);
    ui.postDelayed(() -> watchTrial(token), 40);
  }

  private void watchTrial(int token) {
    if (check == null || token != checkToken) return;
    int elapsed = (int) (SystemClock.uptimeMillis() - trialAt);
    boolean moved = check.observed(lux, elapsed);
    if (!moved && elapsed < LightCheck.WINDOW) {
      ui.postDelayed(() -> watchTrial(token), 40);
      return;
    }
    check.record(moved);
    cancel();
    if (check.finished == LightCheck.COUNT) {
      String measurement = check.summary();
      getSharedPreferences("lamp", MODE_PRIVATE)
          .edit()
          .putString("measurement", measurement)
          .apply();
      finishCheck(measurement);
      return;
    }
    result = check.hits + " of " + check.finished + " observed · " + Math.round(lux) + " lx";
    refresh();
    ui.postDelayed(() -> beginTrial(token), LightCheck.SETTLE);
  }

  private void finishCheck(String text) {
    if (check == null) return;
    check = null;
    checkToken++;
    getSystemService(SensorManager.class).unregisterListener(meter);
    String previous = getSharedPreferences("lamp", MODE_PRIVATE).getString("measurement", "");
    result =
        previous.isEmpty() || previous.equals(text) ? text : text + "\nPrevious test\n" + previous;
    cancel();
  }

  void connectOrSetup() {
    if (mac != null || scan != null) {
      disconnect();
      say("");
      return;
    }
    if (!allowed()) {
      requestPermissions(PERMS, 7);
      return;
    }
    if (bt == null) {
      say("No system Bluetooth adapter found.");
      return;
    }
    if (!bt.isEnabled()) {
      startActivity(new android.content.Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
      return;
    }
    findMac();
  }

  void confirm() {
    new AlertDialog.Builder(this)
        .setTitle("Replace the dial?")
        .setMessage(
            "Only try this with your MJGJD01YL. If it works, the original dial will stop"
                + " controlling it until paired again.\n\n"
                + "Unplug the lamp and reconnect its power. Within 20 seconds tap Send here. Hold"
                + " your phone close to the lamp and watch for a flash.")
        .setPositiveButton("Send pairing signal", (d, w) -> send(Key.PAIR))
        .setNegativeButton("Cancel", null)
        .show();
  }

  boolean allowed() {
    for (String p : PERMS)
      if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
    return true;
  }

  void say(String msg) {
    status = msg;
    refresh();
  }

  boolean bonded() {
    return mac != null && allowed() && mac.getDevice().getBondState() != BluetoothDevice.BOND_NONE;
  }

  Route route() {
    return Route.select(
        scan != null,
        mac != null,
        subscribed,
        bonded(),
        tx == BluetoothDevice.PHY_LE_2M,
        mtu,
        limit);
  }

  boolean linked() {
    return route() == Route.WRITES;
  }

  void report(String message) {
    if (mac == null || pipe == null || !subscribed || !allowed()) return;
    try {
      mac.writeCharacteristic(
          pipe,
          message.getBytes(StandardCharsets.US_ASCII),
          BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
    } catch (RuntimeException ignored) {
    } // Optional status must not prevent lamp transmission
  }

  void refresh() {
    boolean permission = allowed();
    boolean ready = permission && bt != null && bt.isEnabled();
    boolean two = ready && bt.isLe2MPhySupported();
    limit =
        two && bt.isLeExtendedAdvertisingSupported() ? bt.getLeMaximumAdvertisingDataLength() : 0;
    boolean alone = mac == null && scan == null;
    boolean pairing = working && sending == Key.PAIR;
    if (working || check != null)
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (!pageReady || isDestroyed()) return;
    try {
      JSONObject s = new JSONObject();
      s.put("permission", permission)
          .put("active", working)
          .put("paired", subscribed)
          .put("testing", check != null)
          .put("result", result)
          .put("canCheck", route() == Route.ADVERTISING && !pairing)
          .put("mode", Train.MODES[Train.supported(mode, limit)])
          .put("compare", limit >= Train.EXTENT)
          .put("status", status)
          .put("pairing", pairing)
          .put("enabled", ready && route() != Route.WAIT && !pairing && check == null)
          .put(
              "command",
              sending == null || SystemClock.uptimeMillis() >= burst.nextAt ? "" : sending.name())
          .put("pending", burst.pending())
          .put(
              "details",
              Build.MODEL
                  + " · "
                  + (two ? "2M" : "No 2M reported")
                  + " · "
                  + limit
                  + " B · "
                  + radioInfo())
          .put(
              "link",
              !alone
                  ? (scan != null ? "Cancel search" : subscribed ? "Mac connected" : "Connecting…")
                  : !permission ? "Allow Bluetooth" : !ready ? "Enable Bluetooth" : "Connect Mac");
      page.evaluateJavascript("window.sync && window.sync(" + s.toString() + ")", null);
    } catch (org.json.JSONException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  public void onResume() {
    super.onResume();
    foreground = true;
    refresh();
  }

  public void onRequestPermissionsResult(int r, String[] p, int[] g) {
    super.onRequestPermissionsResult(r, p, g);
    if (!allowed())
      say("LampDesk needs Nearby devices. Check Settings → Apps → LampDesk → Permissions.");
    else say("");
  }

  public void onStop() {
    foreground = false;
    super.onStop();
    boolean busy = working || mac != null || scan != null;
    disconnect();
    if (busy) say("");
  }

  void stopCurrent() {
    job++;
    ui.removeCallbacks(updateStats);
    working = false;
    sending = null;
    if (adv != null)
      for (AdvertisingSetCallback a : new ArrayList<>(activeAds)) {
        try {
          adv.stopAdvertisingSet(a);
        } catch (RuntimeException ignored) {
        }
      }
    activeAds.clear();
    running.clear();
    primary = null;
    adv = null;
  }

  void cancel() {
    ui.removeCallbacks(drain);
    burst.clear();
    stopCurrent();
    refresh();
  }

  void send(Key key) {
    if (!foreground || !allowed() || !bt.isEnabled() || sending == Key.PAIR) return;
    if (route() == Route.WAIT) {
      say("Waiting for the radio");
      return;
    }
    if (key == Key.PAIR && (working || burst.pending() > 0)) return;
    if (key == Key.TOGGLE && sending == Key.TOGGLE && SystemClock.uptimeMillis() < burst.nextAt)
      return;
    if (!burst.offer(key)) return;
    nextAction();
  }

  void nextAction() {
    ui.removeCallbacks(drain);
    if (!foreground || burst.pending() == 0) return;
    long now = SystemClock.uptimeMillis();
    Burst.Action action = burst.take(now);
    if (action == null) {
      ui.postAtTime(drain, burst.nextAt);
      refresh();
      return;
    }
    if (working) stopCurrent();
    if (route() == Route.WAIT || !allowed() || !bt.isEnabled()) {
      fail("Bluetooth unavailable");
      return;
    }
    Key key = action.key;
    counter = (counter + 1) & 255;
    getSharedPreferences("lamp", MODE_PRIVATE).edit().putInt("seq", counter).apply();
    working = true;
    int id = ++job;
    sending = key;
    boolean writeMode = linked();
    byte[] data =
        Signal.payload(
            remote, counter, key, action.step, writeMode, writeMode ? mtu - 3 : limit - 18);
    int ms = key == Key.PAIR ? 14000 : writeMode ? 3300 : Train.WINDOW;
    status = "";
    try {
      if (writeMode) {
        accepted = 0;
        pump(id, data, now + ms);
      } else broadcast(id, data, ms, now);
      refresh();
    } catch (RuntimeException e) {
      fail("Radio busy. Try again.");
      return;
    }
    if (burst.pending() > 0) ui.postAtTime(drain, burst.nextAt);
    ui.postAtTime(
        () -> {
          if (job == id) refresh();
        },
        burst.nextAt + 5);
  }

  void fail(String msg) {
    if (check != null && !msg.isEmpty()) {
      finishCheck(msg);
      return;
    }
    cancel();
    say(msg);
  }

  private final Set<AdvertisingSetCallback> running = new HashSet<>();
  private AdvertisingSetCallback primary;
  private Train train;
  private long requested;
  private int waveNumber;

  private String radioInfo() {
    if (train == null) return "No broadcast yet";
    return "Peak "
        + train.peak
        + " · "
        + train.starts
        + " starts"
        + (train.extended ? " · " + train.extendedStarts + " long" : "")
        + " · "
        + train.failures
        + " rejected"
        + (train.failures == 0 ? "" : " (" + train.lastError + ")")
        + (train.firstMs < 0 ? "" : " · " + train.firstMs + " ms to radio start");
  }

  private void retire(AdvertisingSetCallback cb) {
    if (cb == null || !activeAds.remove(cb)) return;
    if (cb == primary) primary = null;
    running.remove(cb);
    try {
      adv.stopAdvertisingSet(cb);
    } catch (RuntimeException ignored) {
    }
  }

  private AdvertiseData extendedData(byte[] bytes) {
    // Fixed-size records can be serialized in any order. Reuse the same
    // sequence number and command across the entire transmission.
    var builder = new AdvertiseData.Builder();
    byte[] body = Arrays.copyOf(bytes, Train.RECORD - 18);
    for (int i = 0; i < Train.COPIES; i++) {
      var uuid = new UUID(DATA.getMostSignificantBits(), DATA.getLeastSignificantBits() + i);
      builder.addServiceData(new ParcelUuid(uuid), body);
    }
    return builder.build();
  }

  private final Runnable updateStats = this::refresh;

  private void updateSoon() {
    if (!ui.hasCallbacks(updateStats)) ui.postDelayed(updateStats, 100);
  }

  void broadcast(int id, byte[] bytes, int ms, long now) {
    adv = bt.getBluetoothLeAdvertiser();
    if (adv == null) {
      fail("Bluetooth advertiser unavailable.");
      return;
    }
    var ad = new AdvertiseData.Builder().addServiceData(new ParcelUuid(DATA), bytes).build();
    int choice = sending == Key.PAIR ? Train.SINGLE : check != null ? check.mode() : mode;
    train = new Train(Train.supported(choice, limit), ms);
    requested = now;
    AdvertiseData chain = null;
    if (train.extended) {
      try {
        chain = extendedData(bytes);
      } catch (IllegalArgumentException e) {
        train.error(-1, true);
      }
    }
    final AdvertiseData longer = chain;
    for (int i = 0; i < train.waves(); i++) {
      final int w = i;
      if (w == 0) wave(id, ad, longer, w);
      else
        ui.postAtTime(
            () -> {
              if (id == job) wave(id, ad, longer, w);
            },
            requested + Train.TIMES[w]);
    }
    ui.postAtTime(
        () -> {
          if (id != job) return;
          if (train.starts == 0) {
            report("ERR");
            fail("No radio slots. Try Bluetooth again.");
          } else {
            report("AD END");
            fail("");
          }
        },
        requested + ms);
  }

  private void wave(int id, AdvertiseData ad, AdvertiseData chain, int w) {
    waveNumber = w;
    for (var old : new ArrayList<>(activeAds)) if (old != primary) retire(old);
    boolean anchored = primary != null;
    int lanes = train.lanes(w, anchored);
    for (int i = 0; i < lanes; i++) {
      final int slot = i;
      Runnable start = () -> startSet(id, w, slot, slot == 0 && !anchored, ad, chain);
      if (i == 0) start.run();
      else ui.postAtTime(start, requested + Train.TIMES[w] + train.offset(i));
    }
  }

  private void startSet(
      int id, int w, int slot, boolean keep, AdvertiseData ad, AdvertiseData chain) {
    if (id != job || w != waveNumber || !foreground) return;
    long elapsed = SystemClock.uptimeMillis() - requested;
    int remaining = (int) (Train.TIMES[w] + train.duration(w, keep) - elapsed);
    if (remaining < 90) return;
    boolean longer = chain != null && train.useLong(w, slot);
    var cb =
        new AdvertisingSetCallback() {
          @Override
          public void onAdvertisingSetStarted(AdvertisingSet set, int power, int code) {
            if (job != id || !activeAds.contains(this)) return;
            if (code != ADVERTISE_SUCCESS) {
              rejected(id, w, slot, this, code, longer, ad);
              return;
            }
            running.add(this);
            train.success((int) (SystemClock.uptimeMillis() - requested), running.size(), longer);
            if (train.starts == 1) report("AD ON");
            updateSoon();
          }

          @Override
          public void onAdvertisingEnabled(AdvertisingSet set, boolean enabled, int code) {
            if (job == id && !enabled) retire(this);
          }
        };
    activeAds.add(cb);
    if (keep) primary = cb;
    try {
      var params =
          new AdvertisingSetParameters.Builder()
              .setLegacyMode(false)
              .setConnectable(false)
              .setScannable(false)
              .setInterval(keep ? AdvertisingSetParameters.INTERVAL_MIN : train.interval(w, slot))
              .setPrimaryPhy(BluetoothDevice.PHY_LE_1M)
              .setSecondaryPhy(BluetoothDevice.PHY_LE_2M)
              .setTxPowerLevel(
                  keep
                      ? AdvertisingSetParameters.TX_POWER_MEDIUM
                      : AdvertisingSetParameters.TX_POWER_HIGH)
              .build();
      adv.startAdvertisingSet(params, longer ? chain : ad, null, null, null, remaining / 10, 0, cb);
    } catch (RuntimeException e) {
      rejected(id, w, slot, cb, -1, longer, ad);
    }
  }

  private void rejected(
      int id,
      int w,
      int slot,
      AdvertisingSetCallback cb,
      int code,
      boolean longer,
      AdvertiseData ad) {
    train.error(code, longer);
    retire(cb);
    if (!train.multi) {
      report("ERR");
      fail("Bluetooth error " + code + ". Try again.");
      return;
    }
    // Retry an unsupported long advertisement only once, with the short payload.
    if (longer) ui.postDelayed(() -> startSet(id, w, slot, false, ad, null), 35);
    updateSoon();
  }

  void pump(int id, byte[] bytes, long until) {
    if (job != id) return;
    if (!linked()) {
      fail("Lost the 2M link.");
      return;
    }
    if (SystemClock.uptimeMillis() >= until) {
      fail("");
      return;
    }
    try {
      int code =
          mac.writeCharacteristic(pipe, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
      if (code == BluetoothStatusCodes.SUCCESS) accepted++;
      else if (code != BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY) {
        fail("Write failed (" + code + ").");
        return;
      }
    } catch (RuntimeException e) {
      fail("Connection lost.");
      return;
    }
    ui.postDelayed(() -> pump(id, bytes, until), 24);
  }

  void stopScan() {
    if (scan != null && scanner != null)
      try {
        scanner.stopScan(scan);
      } catch (RuntimeException ignored) {
      }
    scan = null;
    scanner = null;
  }

  void disconnect() {
    finishCheck("Test stopped.");
    stopScan();
    BluetoothGatt g = mac;
    mac = null;
    pipe = null;
    mtu = 23;
    tx = 0;
    subscribed = false;
    if (g != null)
      try {
        g.disconnect();
        g.close();
      } catch (RuntimeException ignored) {
      }
    cancel();
  }

  void findMac() {
    scanner = bt.getBluetoothLeScanner();
    if (scanner == null) {
      say("Bluetooth scan unavailable.");
      return;
    }
    ScanCallback cb =
        new ScanCallback() {
          public void onScanResult(int type, ScanResult result) {
            if (scan != this) return;
            stopScan();
            // A bonded connection is a command channel. Send the lamp pattern separately.
            try {
              mac =
                  result
                      .getDevice()
                      .connectGatt(
                          Main.this,
                          false,
                          events,
                          BluetoothDevice.TRANSPORT_LE,
                          BluetoothDevice.PHY_LE_1M_MASK,
                          ui);
              if (mac == null) {
                say("Unable to start Mac connection.");
                return;
              }
              BluetoothGatt target = mac;
              say("Connecting to the LampDesk service…");
              ui.postDelayed(
                  () -> {
                    if (mac == target && !subscribed) {
                      disconnect();
                      say("Connection timed out. Check the Mac app.");
                    }
                  },
                  16000);
            } catch (RuntimeException ex) {
              disconnect();
              say("Connection failed. " + ex.getMessage());
            }
          }

          public void onScanFailed(int code) {
            if (scan == this) {
              stopScan();
              say("Scan failed (" + code + "). Try again shortly.");
            }
          }
        };
    scan = cb;
    say("Looking for Light Bar…");
    try {
      scanner.startScan(
          Collections.singletonList(
              new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build()),
          new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
          cb);
    } catch (RuntimeException e) {
      stopScan();
      say("Scan failed.");
      return;
    }
    ui.postDelayed(
        () -> {
          if (scan == cb) {
            stopScan();
            say("No LampDesk service found. Start the Mac app first.");
          }
        },
        12000);
  }

  final BluetoothGattCallback events =
      new BluetoothGattCallback() {
        void end(String msg) {
          disconnect();
          say(msg);
        }

        public void onConnectionStateChange(BluetoothGatt g, int err, int state) {
          if (mac != g) return;
          if (err != 0 || state == BluetoothProfile.STATE_DISCONNECTED) {
            end("Mac disconnected (" + err + ").");
            return;
          }
          if (state == BluetoothProfile.STATE_CONNECTED && !g.discoverServices())
            end("Cannot read LampDesk services.");
        }

        public void onServicesDiscovered(BluetoothGatt g, int err) {
          if (mac != g) return;
          var s = g.getService(SERVICE);
          if (err != 0
              || s == null
              || s.getCharacteristic(COMMAND) == null
              || (pipe = s.getCharacteristic(DATA)) == null) {
            end("Missing LampDesk service.");
            return;
          }
          if (bonded()) {
            subscribe(g);
            return;
          }
          if (!g.requestMtu(247)) {
            subscribe(g);
            return;
          }
          ui.postDelayed(
              () -> {
                if (mac == g && registration != g) subscribe(g);
              },
              2400);
        }

        BluetoothGatt registration, reported;

        public void onMtuChanged(BluetoothGatt g, int size, int err) {
          if (mac != g) return;
          if (err == 0) mtu = size;
          refresh();
          subscribe(g);
        }

        void subscribe(BluetoothGatt g) {
          if (pipe == null || registration == g) return;
          registration = g;
          var c = g.getService(SERVICE).getCharacteristic(COMMAND);
          var desc = c.getDescriptor(CCC);
          if (desc == null
              || !g.setCharacteristicNotification(c, true)
              || g.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                  != BluetoothStatusCodes.SUCCESS) end("Mac notifications unavailable.");
        }

        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int err) {
          if (mac != g) return;
          if (err != 0) {
            end("Mac subscription failed.");
            return;
          }
          subscribed = true;
          if (bonded()) {
            report("READY");
            say(limit >= 66 ? "" : "No 2M advertising support");
            return;
          }
          say("Checking the radio speed…");
          try {
            g.setPreferredPhy(BluetoothDevice.PHY_LE_2M_MASK, BluetoothDevice.PHY_LE_2M_MASK, 0);
          } catch (IllegalArgumentException | UnsupportedOperationException e) {
            g.readPhy();
          }
          ui.postDelayed(
              () -> {
                if (g == mac) g.readPhy();
              },
              1200);
        }

        public void onPhyRead(BluetoothGatt g, int t, int r, int err) {
          onPhyUpdate(g, t, r, err);
        }

        public void onPhyUpdate(BluetoothGatt g, int t, int r, int err) {
          if (mac != g) return;
          if (err == 0) tx = t;
          if (bonded()) {
            refresh();
            return;
          }
          // One short diagnostic write per connection, never a lamp command.
          if (subscribed && err == 0 && reported != g && !working) {
            byte[] diag =
                (t == 2 ? "2M" : t == 1 ? "1M / slow" : "coded")
                    .getBytes(StandardCharsets.US_ASCII);
            if (g.writeCharacteristic(
                    pipe, diag, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                == BluetoothStatusCodes.SUCCESS) reported = g;
          }
          if (!working && subscribed)
            say(
                linked()
                    ? "Mac connected at 2M. Check the lamp model before pairing."
                    : tx == 0
                        ? "Mac connected. Android hasn't reported a speed yet."
                        : "Mac connected, but this link cannot send the lamp’s 2M signal.");
          else refresh();
        }

        public void onCharacteristicChanged(
            BluetoothGatt g, BluetoothGattCharacteristic c, byte[] bytes) {
          if (check != null
              || g != mac
              || !subscribed
              || !COMMAND.equals(c.getUuid())
              || bytes.length > 2) return;
          Key key = Key.desktop(new String(bytes, StandardCharsets.US_ASCII));
          if (key != null) send(key);
        }

        public void onCharacteristicWrite(
            BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
          if (g == mac && working && linked() && status != 0)
            fail("Mac write error (" + status + ").");
        }
      };
}
