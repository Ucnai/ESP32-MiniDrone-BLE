package ro.drone.control;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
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
    boolean scanning, ready, busy, demo = true, armed, imuOK, foreground;
    String pending = "", link = "DEMO — fără dronă";
    int pitch, roll, direction, speed = 30, actualPitch, actualRoll;
    float throttle;
    long writeStarted, lastStatus, scanGeneration;
    TextView connection, telemetry, speedLabel, stateLabel;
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
        TextView title = text("DRONE / BLE", 23);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        connection = text(link, 13);
        header.addView(connection);
        connectButton = button("CONECTARE", () -> {
            if (gatt != null || scanning) disconnect("Deconectat");
            else connect();
        });
        header.addView(connectButton);
        header.addView(button("DEMO", () -> {
            disconnect("DEMO — fără dronă");
            demo = true;
            refresh();
        }));
        root.addView(header);
        LinearLayout middle = new LinearLayout(this);
        middle.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout left = vertical();
        left.setGravity(Gravity.CENTER);
        middle.addView(left, new LinearLayout.LayoutParams(0, -1, 1));
        TextView label = text("DIRECȚIE / 8 POZIȚII", 15);
        left.addView(label);
        stick = new Stick(false);
        left.addView(stick, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout center = vertical();
        center.setGravity(Gravity.CENTER);
        center.setPadding(dp(12), 0, dp(12), 0);
        middle.addView(center, new LinearLayout.LayoutParams(0, -1, 1));
        stateLabel = text("DISARMED", 19);
        center.addView(stateLabel);
        telemetry = text("Throttle 0 / 220", 17);
        telemetry.setGravity(Gravity.CENTER);
        center.addView(telemetry);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(220);
        center.addView(bar, new LinearLayout.LayoutParams(-1, dp(12)));
        armButton = button("ARM", () -> {
            if (!armed && (demo || (ready && imuOK))) {
                neutral();
                throttle = 0;
                if (demo) armed = true;
                else pending = "A";
                refresh();
            }
        });
        center.addView(armButton, new LinearLayout.LayoutParams(-1, -2));
        Button stop = button("STOP", () -> stop());
        stop.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(185, 28, 28)));
        stop.setTextColor(Color.WHITE);
        center.addView(stop, new LinearLayout.LayoutParams(-1, dp(62)));
        LinearLayout right = vertical();
        right.setGravity(Gravity.CENTER);
        middle.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        right.addView(text("THROTTLE / MANETĂ", 15));
        lever = new Stick(true);
        right.addView(lever, new LinearLayout.LayoutParams(-1, 0, 1));
        speedLabel = text("Viteză throttle: 30 PWM/s", 14);
        root.addView(speedLabel);
        SeekBar seek = new SeekBar(this);
        seek.setMax(95);
        seek.setProgress(25);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                speed = p + 5;
                speedLabel.setText("Viteză throttle: " + speed + " PWM/s");
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        root.addView(seek);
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
        throttle = 0;
        pending = demo ? "" : "X";
        refresh();
        if (!demo) sendTick();
    }

    void refresh() {
        connection.setText(link);
        stateLabel.setText(armed ? "ARMED" : "DISARMED");
        stateLabel.setTextColor(armed ? Color.GREEN : Color.LTGRAY);
        telemetry.setText("Throttle " + (int) throttle + " / 220\nPitch " + (demo ? pitch : actualPitch) + "°   Roll " + (demo ? roll : actualRoll) + "°");
        bar.setProgress((int) throttle);
        armButton.setEnabled(!armed && (demo || (ready && imuOK)) && !pending.equals("A"));
        connectButton.setText(gatt != null || scanning ? "DECONECTARE" : "CONECTARE");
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
        ready = busy = armed = imuOK = false;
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
