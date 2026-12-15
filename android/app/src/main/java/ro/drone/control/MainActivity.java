package ro.drone.control;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

public class MainActivity extends Activity {
    static final UUID SERVICE = UUID.fromString("b7c9f5a1-6d2e-4f8b-9a13-2c4d5e6f7081");
    static final UUID CONTROL = UUID.fromString("d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b63");
    static final UUID STATUS = UUID.fromString("d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b64");
    static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    final Handler handler = new Handler(Looper.getMainLooper());
    BluetoothLeScanner scanner;
    BluetoothGatt gatt;
    BluetoothGattCharacteristic control;
    boolean scanning, ready, busy, demo = true, armed, imuOK, foreground, startRequested;
    String pending = "", link = "DEMO — fără dronă";
    int pitch, roll, direction, speed = 30, actualPitch, actualRoll;
    float throttle;
    long writeStarted, lastStatus, scanGeneration;
    TextView speedLabel;
    View connectionIndicator;
    final GradientDrawable connectionBackground = new GradientDrawable();
    final GradientDrawable startBackground = new GradientDrawable();
    Button armButton, connectButton;
    ProgressBar bar;
    Stick stick, lever;
    final int bg = Color.rgb(17, 24, 39), panel = Color.rgb(30, 41, 59), accent = Color.rgb(56, 189, 248);

    int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + .5f);
    }

    TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        return t;
    }

    LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    Button button(String s, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUI();
    }

    void buildUI() {
        LinearLayout root = vertical();
        root.setBackgroundColor(bg);
        root.setPadding(dp(18), dp(10), dp(18), dp(10));
        setContentView(root);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout connectionControls = new LinearLayout(this);
        connectionControls.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(connectionControls, new LinearLayout.LayoutParams(0, -1, 1));
        connectionIndicator = new View(this);
        connectionBackground.setShape(GradientDrawable.OVAL);
        connectionIndicator.setBackground(connectionBackground);
        LinearLayout.LayoutParams indicatorParams = new LinearLayout.LayoutParams(dp(10), dp(10));
        indicatorParams.setMarginEnd(dp(6));
        connectionControls.addView(connectionIndicator, indicatorParams);
        connectButton = button("CONECTARE", () -> {
            if (gatt != null || scanning) disconnect("Deconectat");
            else connect();
        });
        connectButton.setTextSize(12);
        connectButton.setMinWidth(0);
        connectButton.setMinimumWidth(0);
        connectButton.setPadding(dp(8), 0, dp(8), 0);
        connectionControls.addView(connectButton);
        Button demoButton = button("DEMO", () -> {
            disconnect("DEMO — fără dronă");
            demo = true;
            refresh();
        });
        demoButton.setTextSize(12);
        demoButton.setMinWidth(0);
        demoButton.setMinimumWidth(0);
        demoButton.setPadding(dp(8), 0, dp(8), 0);
        connectionControls.addView(demoButton);
        armButton = button("START", () -> {
            if (armed || startRequested) {
                stop();
            } else if ((demo || (ready && imuOK)) && !pending.equals("X")) {
                neutral();
                throttle = 0;
                if (demo) {
                    armed = true;
                } else {
                    startRequested = true;
                    pending = "A";
                }
                refresh();
            }
        });
        armButton.setTextColor(Color.WHITE);
        armButton.setTextSize(15);
        armButton.setPadding(0, 0, 0, 0);
        startBackground.setCornerRadius(dp(12));
        armButton.setBackground(new RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), startBackground, null));
        header.addView(armButton, new LinearLayout.LayoutParams(dp(112), dp(48)));
        LinearLayout settingsControls = new LinearLayout(this);
        settingsControls.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        header.addView(settingsControls, new LinearLayout.LayoutParams(0, -1, 1));
        ImageButton settingsButton = new ImageButton(this);
        settingsButton.setImageResource(android.R.drawable.ic_menu_preferences);
        settingsButton.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        settingsButton.setBackgroundColor(Color.TRANSPARENT);
        settingsButton.setContentDescription("Setări");
        settingsControls.addView(settingsButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(56)));
        LinearLayout middle = new LinearLayout(this);
        middle.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout left = vertical();
        left.setGravity(Gravity.CENTER);
        middle.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
        TextView label = text("DIRECȚIE", 15);
        left.addView(label);
        stick = new Stick(false);
        left.addView(stick, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout center = vertical();
        center.setGravity(Gravity.CENTER);
        center.setPadding(dp(12), 0, dp(12), 0);
        middle.addView(center, new LinearLayout.LayoutParams(0, -1, .45f));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(220);
        center.addView(bar, new LinearLayout.LayoutParams(-1, dp(12)));
        LinearLayout right = vertical();
        right.setGravity(Gravity.CENTER);
        middle.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        right.addView(text("THROTTLE", 15));
        lever = new Stick(true);
        right.addView(lever, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout settingsPanel = vertical();
        settingsPanel.setVisibility(View.GONE);
        settingsPanel.setPadding(dp(12), dp(8), dp(12), 0);
        settingsPanel.setBackgroundColor(panel);
        root.addView(settingsPanel);
        settingsButton.setOnClickListener(v -> {
            stick.release();
            lever.release();
            boolean show = settingsPanel.getVisibility() != View.VISIBLE;
            settingsPanel.setVisibility(show ? View.VISIBLE : View.GONE);
            settingsButton.setContentDescription(show ? "Închide setările" : "Setări");
            settingsButton.setSelected(show);
        });
        speedLabel = text("Viteza de schimbare a throttle-ului: " + speed + " PWM/s", 14);
        settingsPanel.addView(speedLabel);
        SeekBar seek = new SeekBar(this);
        seek.setMax(95);
        seek.setProgress(speed - 5);
        seek.setContentDescription("Viteza de schimbare a throttle-ului");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                speed = p + 5;
                speedLabel.setText("Viteza de schimbare a throttle-ului: " + speed + " PWM/s");
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        settingsPanel.addView(seek, new LinearLayout.LayoutParams(-1, dp(48)));
        refresh();
    }

    void neutral() {
        pitch = roll = direction = 0;
        if (stick != null) {
            stick.invalidate();
            lever.invalidate();
        }
    }

    void stop() {
        neutral();
        armed = false;
        startRequested = false;
        throttle = 0;
        pending = demo ? "" : "X";
        refresh();
        if (!demo) sendTick();
    }

    void refresh() {
        connectionBackground.setColor(demo ? accent : ready && imuOK ? Color.GREEN : scanning || gatt != null ? Color.YELLOW : Color.GRAY);
        connectionIndicator.setContentDescription(link);
        bar.setProgress((int) throttle);
        bar.setContentDescription("Throttle " + (int) throttle + " din 220");
        boolean canStop = armed || startRequested;
        armButton.setText(canStop ? "STOP" : "START");
        armButton.setEnabled(canStop || ((demo || (ready && imuOK)) && !pending.equals("X")));
        startBackground.setColor(canStop ? Color.rgb(185, 28, 28) : Color.rgb(21, 128, 61));
        armButton.setAlpha(armButton.isEnabled() ? 1f : .4f);
        connectButton.setText(gatt != null || scanning ? "DECONECTARE" : "CONECTARE");
        connectButton.setContentDescription(connectButton.getText() + ". " + link);
    }

    final Runnable tick = new Runnable() {
        public void run() {
            if (!foreground) return;
            if (demo && armed)
                throttle = Math.max(0, Math.min(220, throttle + direction * speed * .1f));
            else if (!demo) {
                if (ready && SystemClock.elapsedRealtime() - lastStatus > 1500) {
                    disconnect("Telemetrie pierdută");
                } else sendTick();
            }
            refresh();
            handler.postDelayed(this, 100);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        foreground = false;
        handler.removeCallbacks(tick);
        stop();
        if (!demo) disconnect("Aplicație în fundal");
        super.onPause();
    }

    boolean permission() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    void connect() {
        if (!permission()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}, 1);
            return;
        }
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            link = "Activează Bluetooth";
            refresh();
            return;
        }
        stop();
        demo = false;
        link = "Caut AACIT_DRONE…";
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            link = "Scanare indisponibilă";
            refresh();
            return;
        }
        scanning = true;
        long generation = ++scanGeneration;
        try {
            scanner.startScan(Collections.singletonList(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build()), new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCB);
        } catch (Exception e) {
            disconnect("Eroare scanare");
            return;
        }
        handler.postDelayed(() -> {
            if (scanning && scanGeneration == generation) disconnect("ESP32 negăsit");
        }, 10000);
        refresh();
    }

    @Override
    public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (r == 1 && permission()) connect();
    }

    void endScan() {
        if (scanning && scanner != null && permission()) try {
            scanner.stopScan(scanCB);
        } catch (Exception ignored) {
        }
        scanning = false;
        scanGeneration++;
    }

    final ScanCallback scanCB = new ScanCallback() {
        @Override
        public void onScanResult(int t, ScanResult result) {
            handler.post(() -> {
                if (!scanning) return;
                endScan();
                link = "Conectare BLE…";
                try {
                    gatt = result.getDevice().connectGatt(MainActivity.this, false, callback, BluetoothDevice.TRANSPORT_LE);
                    BluetoothGatt attempt = gatt;
                    handler.postDelayed(() -> {
                        if (gatt == attempt && !ready) disconnect("Conectare expirată");
                    }, 12000);
                } catch (Exception e) {
                    disconnect("Conectare eșuată");
                }
                refresh();
            });
        }

        @Override
        public void onScanFailed(int code) {
            handler.post(() -> disconnect("Scanare eșuată: " + code));
        }
    };

    void disconnect(String message) {
        endScan();
        BluetoothGatt old = gatt;
        gatt = null;
        ready = busy = armed = imuOK = startRequested = false;
        control = null;
        pending = "";
        neutral();
        throttle = 0;
        if (old != null) try {
            old.disconnect();
            old.close();
        } catch (Exception ignored) {
        }
        link = message;
        refresh();
    }

    final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            handler.post(() -> {
                if (g != gatt) return;
                if (status == 0 && newState == BluetoothProfile.STATE_CONNECTED) {
                    if (!g.discoverServices()) disconnect("Discovery eșuat");
                } else disconnect("BLE deconectat");
            });
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            handler.post(() -> {
                if (g != gatt) return;
                BluetoothGattService svc = g.getService(SERVICE);
                if (status != 0 || svc == null) {
                    disconnect("Serviciu BLE lipsă");
                    return;
                }
                control = svc.getCharacteristic(CONTROL);
                BluetoothGattCharacteristic tele = svc.getCharacteristic(STATUS);
                if (control == null || tele == null) {
                    disconnect("Caracteristici BLE lipsă");
                    return;
                }
                BluetoothGattDescriptor d = tele.getDescriptor(CCC);
                if (d == null || !g.setCharacteristicNotification(tele, true)) {
                    disconnect("Notify indisponibil");
                    return;
                }
                boolean ok;
                if (Build.VERSION.SDK_INT >= 33)
                    ok = g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS;
                else {
                    d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    ok = g.writeDescriptor(d);
                }
                if (!ok) disconnect("Eroare activare notify");
            });
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            handler.post(() -> {
                if (g != gatt) return;
                if (status != 0) {
                    disconnect("Notify eșuat");
                    return;
                }
                ready = true;
                lastStatus = SystemClock.elapsedRealtime();
                link = "BLE conectat";
                pending = "X";
                refresh();
            });
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            handler.post(() -> {
                if (g != gatt) return;
                busy = false;
                if (status != 0) {
                    disconnect("Eroare transmisie");
                    return;
                }
                if (pending.equals("X")) sendTick();
            });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            receive(g, c, value.clone());
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT < 33) receive(g, c, c.getValue().clone());
        }
    };

    void receive(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] bytes) {
        if (!STATUS.equals(c.getUuid())) return;
        handler.post(() -> {
            if (g != gatt || !ready) return;
            try {
                String[] a = new String(bytes, StandardCharsets.US_ASCII).split(",");
                if (a.length != 5) return;
                boolean nextArmed = Integer.parseInt(a[0]) == 1;
                float nextThrottle = Integer.parseInt(a[1]);
                actualPitch = Integer.parseInt(a[2]);
                actualRoll = Integer.parseInt(a[3]);
                imuOK = Integer.parseInt(a[4]) == 1;
                lastStatus = SystemClock.elapsedRealtime();
                if (!pending.equals("X")) {
                    armed = nextArmed;
                    if (armed) startRequested = false;
                    throttle = nextThrottle;
                }
                if (!armed && !pending.equals("A")) neutral();
                link = imuOK ? "BLE conectat" : "BLE / MPU indisponibil";
                refresh();
            } catch (Exception ignored) {
            }
        });
    }

    void sendTick() {
        if (!ready || gatt == null || control == null) return;
        if (busy) {
            if (SystemClock.elapsedRealtime() - writeStarted > 400) disconnect("BLE blocat");
            return;
        }
        String message = pending.isEmpty() ? String.format(Locale.US, "C,%d,%d,%d,%d", pitch, roll, direction, speed) : pending;
        byte[] data = message.getBytes(StandardCharsets.US_ASCII);
        boolean ok;
        try {
            if (Build.VERSION.SDK_INT >= 33)
                ok = gatt.writeCharacteristic(control, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS;
            else {
                control.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                control.setValue(data);
                ok = gatt.writeCharacteristic(control);
            }
        } catch (Exception e) {
            disconnect("Eroare BLE");
            return;
        }
        if (ok) {
            pending = "";
            busy = true;
            writeStarted = SystemClock.elapsedRealtime();
        } else disconnect("BLE ocupat / eroare");
    }

    class Stick extends View {
        final boolean throttleStick;
        final Paint paint = new Paint(3);
        int pointer = -1;

        Stick(boolean t) {
            super(MainActivity.this);
            throttleStick = t;
            setContentDescription(t ? "Manetă throttle" : "Joystick direcție");
        }

        void color(int c) {
            paint.setColor(c);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(getWidth(), getHeight()) * .40f;
            if (r <= 0) return;
            if (throttleStick) {
                color(panel);
                c.drawRoundRect(x - r * .35f, y - r, x + r * .35f, y + r, dp(18), dp(18), paint);
                color(Color.GRAY);
                c.drawRoundRect(x - dp(3), y - r * .8f, x + dp(3), y + r * .8f, dp(3), dp(3), paint);
                float hy = y - direction * r * .65f;
                color(accent);
                c.drawRoundRect(x - r * .65f, hy - r * .22f, x + r * .65f, hy + r * .22f, dp(10), dp(10), paint);
                color(Color.WHITE);
                paint.setTextSize(dp(14));
                paint.setTextAlign(Paint.Align.CENTER);
                c.drawText("+", x + r * .65f, y - r * .65f, paint);
                c.drawText("−", x + r * .65f, y + r * .7f, paint);
            } else {
                color(panel);
                c.drawCircle(x, y, r, paint);
                color(Color.GRAY);
                paint.setStrokeWidth(dp(1));
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    c.drawLine(x + (float) Math.sin(a) * r * .73f, y - (float) Math.cos(a) * r * .73f, x + (float) Math.sin(a) * r * .93f, y - (float) Math.cos(a) * r * .93f, paint);
                }
                float hx = x + roll / 12f * r * .55f, hy = y - pitch / 12f * r * .55f;
                color(accent);
                c.drawCircle(hx, hy, r * .28f, paint);
            }
        }

        void release() {
            pointer = -1;
            if (throttleStick) direction = 0;
            else pitch = roll = 0;
            invalidate();
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            int a = e.getActionMasked(), i = e.getActionIndex();
            if (a == MotionEvent.ACTION_DOWN) {
                pointer = e.getPointerId(i);
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_UP || (a == MotionEvent.ACTION_POINTER_UP && e.getPointerId(i) == pointer)) {
                release();
                return true;
            }
            int k = e.findPointerIndex(pointer);
            if (k < 0) return true;
            if (!armed) {
                release();
                return true;
            }
            float dx = e.getX(k) - getWidth() / 2f, dy = e.getY(k) - getHeight() / 2f;
            float r = Math.min(getWidth(), getHeight()) * .40f;
            if (throttleStick) {
                direction = Math.abs(dy) < r * .18f ? 0 : dy < 0 ? 1 : -1;
            } else if (Math.hypot(dx, dy) < r * .22f) {
                pitch = roll = 0;
            } else {
                int sector = (int) Math.round(Math.atan2(dx, -dy) / (Math.PI / 4));
                double angle = sector * Math.PI / 4;
                pitch = (int) Math.signum(Math.round(Math.cos(angle) * 2)) * 12;
                roll = (int) Math.signum(Math.round(Math.sin(angle) * 2)) * 12;
            }
            invalidate();
            return true;
        }
    }
}
