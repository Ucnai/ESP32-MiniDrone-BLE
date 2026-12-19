#include <Arduino.h>
#include <Wire.h>
#include <MPU6050.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>

// ================= BLE CONFIGURATION =================

#define bleServerName "AACIT_DRONE"

#define SERVICE_UUID "b7c9f5a1-6d2e-4f8b-9a13-2c4d5e6f7081"
#define CHARACTERISTIC_UUID "d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b63"
#define STATUS_UUID "d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b64"

BLECharacteristic *controlCharacteristic;
BLECharacteristic *statusCharacteristic;

bool deviceConnected = false;

portMUX_TYPE mux = portMUX_INITIALIZER_UNLOCKED;

const unsigned long COMMAND_TIMEOUT_MS = 500;
unsigned long lastCommandTime = 0;

// ================= MPU6050 CONFIGURATION =================

MPU6050 mpu;

bool imuOK = false;

float angleRoll = 0.0;
float anglePitch = 0.0;

float gyroRollRate = 0.0;
float gyroPitchRate = 0.0;

float gyroRollOffset = 0.0;
float gyroPitchOffset = 0.0;
float gyroYawOffset = 0.0;

const float PITCH_SIGN = 1.0;
const float ROLL_SIGN = 1.0;

unsigned long lastLoopTime = 0;

// ================= MOTOR CONFIGURATION =================

const int MOTOR_FL_PIN = 15;
const int MOTOR_FR_PIN = 23;
const int MOTOR_BL_PIN = 17;
const int MOTOR_BR_PIN = 19;

const int MOTOR_FL_CH = 0;
const int MOTOR_FR_CH = 1;
const int MOTOR_BL_CH = 2;
const int MOTOR_BR_CH = 3;

const int PWM_FREQ = 20000;
const int PWM_RES = 8;

// ================= FLIGHT CONTROL =================

bool armed = false;
bool resetRequested = false;

float throttle = 0.0;

const int maxThrottle = 220;

int throttleDirection = 0;
float throttleSpeed = 30.0;

const float minThrottleSpeed = 5.0;
const float maxThrottleSpeed = 100.0;

float targetPitch = 0.0;
float targetRoll = 0.0;

const float maxTiltDeg = 12.0;

// ================= PID CONFIGURATION =================

float kpRoll = 3.2;
float kiRoll = 0.00;
float kdRoll = 1.2;

float kpPitch = 3.2;
float kiPitch = 0.00;
float kdPitch = 1.2;

float rollIntegral = 0.0;
float pitchIntegral = 0.0;

const float maxCorrection = 80.0;

// ================= MOTOR FUNCTIONS =================

void writeMotor(int pin, int value) {
  value = constrain(value, 0, 255);
  ledcWrite(pin, value);
}

void setMotors(int fl, int fr, int bl, int br) {
  writeMotor(MOTOR_FL_PIN, fl);
  writeMotor(MOTOR_FR_PIN, fr);
  writeMotor(MOTOR_BL_PIN, bl);
  writeMotor(MOTOR_BR_PIN, br);
}

void stopMotors() {
  setMotors(0, 0, 0, 0);
}

// ================= CONTROL RESET =================

void resetPID() {
  rollIntegral = 0.0;
  pitchIntegral = 0.0;
}

void resetControl() {
  armed = false;

  targetPitch = 0.0;
  targetRoll = 0.0;

  throttleDirection = 0;

  resetRequested = true;
}

// ================= BLE CONNECTION =================

class MyServerCallbacks : public BLEServerCallbacks {

  void onConnect(BLEServer *pServer) override {
    portENTER_CRITICAL(&mux);

    resetControl();
    deviceConnected = true;

    portEXIT_CRITICAL(&mux);

    Serial.println("BLE connected");
  }

  void onDisconnect(BLEServer *pServer) override {
    portENTER_CRITICAL(&mux);

    deviceConnected = false;
    resetControl();

    portEXIT_CRITICAL(&mux);

    Serial.println("BLE disconnected");

    pServer->getAdvertising()->start();
  }
};

// ================= BLE TELEMETRY =================

void sendStatus() {
  bool currentArmed;
  bool currentConnection;
  bool currentImu;

  portENTER_CRITICAL(&mux);

  currentArmed = armed;
  currentConnection = deviceConnected;
  currentImu = imuOK;

  portEXIT_CRITICAL(&mux);

  if (!currentConnection) {
    return;
  }

  char message[32];

  snprintf(
    message,
    sizeof(message),
    "%d,%d,%d,%d,%d",
    currentArmed ? 1 : 0,
    (int)throttle,
    (int)anglePitch,
    (int)angleRoll,
    currentImu ? 1 : 0
  );

  statusCharacteristic->setValue(message);
  statusCharacteristic->notify();
}

// ================= BLE COMMANDS =================

class CharacteristicsCallbacks :
  public BLECharacteristicCallbacks {

  void onWrite(BLECharacteristic *characteristic) override {

    String data = characteristic->getValue().c_str();

    unsigned long now = millis();

    if (data == "A") {
      portENTER_CRITICAL(&mux);

      if (deviceConnected && imuOK && !armed) {
        resetControl();

        armed = true;
        lastCommandTime = now;
      }

      portEXIT_CRITICAL(&mux);
    }

    else if (data == "X") {
      portENTER_CRITICAL(&mux);

      resetControl();

      portEXIT_CRITICAL(&mux);
    }

    else if (data.startsWith("C,")) {
      int pitchValue;
      int rollValue;
      int directionValue;
      int speedValue;
      int length = 0;

      int result = sscanf(
        data.c_str(),
        "C,%d,%d,%d,%d%n",
        &pitchValue,
        &rollValue,
        &directionValue,
        &speedValue,
        &length
      );

      if (result != 4 || length != data.length()) {
        return;
      }

      if (pitchValue < -maxTiltDeg ||
          pitchValue > maxTiltDeg ||
          rollValue < -maxTiltDeg ||
          rollValue > maxTiltDeg ||
          directionValue < -1 ||
          directionValue > 1 ||
          speedValue < minThrottleSpeed ||
          speedValue > maxThrottleSpeed) {
        return;
      }

      portENTER_CRITICAL(&mux);

      if (deviceConnected && armed && imuOK) {
        targetPitch = pitchValue;
        targetRoll = rollValue;

        throttleDirection = directionValue;
        throttleSpeed = speedValue;

        lastCommandTime = now;
      }

      portEXIT_CRITICAL(&mux);
    }

    else if (data.startsWith("P,")) {
      char axis;

      float kp;
      float ki;
      float kd;

      int length = 0;

      int result = sscanf(
        data.c_str(),
        "P,%c,%f,%f,%f%n",
        &axis,
        &kp,
        &ki,
        &kd,
        &length
      );

      if (result != 4 || length != data.length()) {
        return;
      }

      if (!isfinite(kp) ||
          !isfinite(ki) ||
          !isfinite(kd)) {
        return;
      }

      if (kp < 0 || kp > 20 ||
          ki < 0 || ki > 5 ||
          kd < 0 || kd > 10) {
        return;
      }

      portENTER_CRITICAL(&mux);

      if (!armed && deviceConnected) {
        if (axis == 'R') {
          kpRoll = kp;
          kiRoll = ki;
          kdRoll = kd;
        }

        else if (axis == 'P') {
          kpPitch = kp;
          kiPitch = ki;
          kdPitch = kd;
        }
      }

      portEXIT_CRITICAL(&mux);
    }
  }
};

// ================= MPU6050 CALIBRATION =================

void calibrateMPU() {
  Serial.println("Calibrating MPU6050...");

  long gyroXSum = 0;
  long gyroYSum = 0;
  long gyroZSum = 0;

  const int samples = 1500;

  for (int i = 0; i < samples; i++) {
    int16_t ax, ay, az;
    int16_t gx, gy, gz;

    mpu.getMotion6(&ax, &ay, &az, &gx, &gy, &gz);

    gyroXSum += gx;
    gyroYSum += gy;
    gyroZSum += gz;

    delay(2);
  }

  gyroRollOffset = gyroYSum / (float)samples;
  gyroPitchOffset = -gyroXSum / (float)samples;
  gyroYawOffset = gyroZSum / (float)samples;

  int16_t ax, ay, az;
  int16_t gx, gy, gz;

  mpu.getMotion6(&ax, &ay, &az, &gx, &gy, &gz);

  float accX = ay / 16384.0;
  float accY = -ax / 16384.0;
  float accZ = az / 16384.0;

  angleRoll = ROLL_SIGN *
              atan2(accY, accZ) * 180.0 / PI;

  anglePitch = PITCH_SIGN *
               atan2(-accX, sqrt(accY * accY + accZ * accZ))
               * 180.0 / PI;

  Serial.println("MPU calibration done");
}

// ================= MPU6050 READINGS =================

void updateMPU(float dt) {
  int16_t ax, ay, az;
  int16_t gx, gy, gz;

  mpu.getMotion6(&ax, &ay, &az, &gx, &gy, &gz);

  float accX = ay / 16384.0;
  float accY = -ax / 16384.0;
  float accZ = az / 16384.0;

  gyroRollRate = ROLL_SIGN *
                 (gy - gyroRollOffset) / 131.0;

  gyroPitchRate = PITCH_SIGN *
                  (-gx - gyroPitchOffset) / 131.0;

  float accRoll = ROLL_SIGN *
                  atan2(accY, accZ) * 180.0 / PI;

  float accPitch = PITCH_SIGN *
                   atan2(-accX, sqrt(accY * accY + accZ * accZ))
                   * 180.0 / PI;

  angleRoll = 0.98 * (angleRoll + gyroRollRate * dt)
            + 0.02 * accRoll;

  anglePitch = 0.98 * (anglePitch + gyroPitchRate * dt)
             + 0.02 * accPitch;
}

// ================= THROTTLE CONTROL =================

void updateThrottle(
  float dt,
  int direction,
  float speed
) {
  throttle += direction * speed * dt;

  throttle = constrain(
    throttle,
    0.0f,
    (float)maxThrottle
  );
}

// ================= SAFETY CHECKS =================

void checkConnection() {
  unsigned long now = millis();

  portENTER_CRITICAL(&mux);

  if (armed) {
    if (!deviceConnected ||
        now - lastCommandTime > COMMAND_TIMEOUT_MS) {
      resetControl();
    }
  }

  portEXIT_CRITICAL(&mux);
}

void checkMPU() {
  static unsigned long lastCheck = 0;

  if (millis() - lastCheck < 100) {
    return;
  }

  lastCheck = millis();

  if (imuOK && !mpu.testConnection()) {
    portENTER_CRITICAL(&mux);

    imuOK = false;
    resetControl();

    portEXIT_CRITICAL(&mux);

    Serial.println("MPU6050 connection lost");
  }
}

// ================= PID CONTROLLER =================

float computePID(
  float target,
  float current,
  float gyroRate,
  float &integral,
  float kp,
  float ki,
  float kd,
  float dt
) {
  float error = target - current;

  if (ki > 0) {
    integral += error * dt;
    integral = constrain(integral, -50.0f, 50.0f);
  } else {
    integral = 0.0;
  }

  float derivative = -gyroRate;

  float correction = kp * error
                   + ki * integral
                   + kd * derivative;

  return constrain(
    correction,
    -maxCorrection,
    maxCorrection
  );
}

// ================= FLIGHT CONTROL LOOP =================

void flightLoop(float dt) {
  bool currentArmed;
  bool currentConnection;
  bool currentImu;
  bool currentReset;

  float currentTargetPitch;
  float currentTargetRoll;

  int currentDirection;
  float currentSpeed;

  float currentKpRoll;
  float currentKiRoll;
  float currentKdRoll;

  float currentKpPitch;
  float currentKiPitch;
  float currentKdPitch;

  portENTER_CRITICAL(&mux);

  currentArmed = armed;
  currentConnection = deviceConnected;
  currentImu = imuOK;
  currentReset = resetRequested;

  currentTargetPitch = targetPitch;
  currentTargetRoll = targetRoll;

  currentDirection = throttleDirection;
  currentSpeed = throttleSpeed;

  currentKpRoll = kpRoll;
  currentKiRoll = kiRoll;
  currentKdRoll = kdRoll;

  currentKpPitch = kpPitch;
  currentKiPitch = kiPitch;
  currentKdPitch = kdPitch;

  resetRequested = false;

  portEXIT_CRITICAL(&mux);

  if (currentReset) {
    throttle = 0.0;
    resetPID();
    stopMotors();
    return;
  }

  if (!currentArmed ||
      !currentConnection ||
      !currentImu) {
    throttle = 0.0;

    resetPID();
    stopMotors();

    return;
  }

  updateThrottle(
    dt,
    currentDirection,
    currentSpeed
  );

  if (throttle < 1.0) {
    stopMotors();
    resetPID();

    return;
  }

  float rollCorrection = computePID(
    currentTargetRoll,
    angleRoll,
    gyroRollRate,
    rollIntegral,
    currentKpRoll,
    currentKiRoll,
    currentKdRoll,
    dt
  );

  float pitchCorrection = computePID(
    currentTargetPitch,
    anglePitch,
    gyroPitchRate,
    pitchIntegral,
    currentKpPitch,
    currentKiPitch,
    currentKdPitch,
    dt
  );

  int motorFL = throttle - pitchCorrection + rollCorrection;
  int motorFR = throttle - pitchCorrection - rollCorrection;
  int motorBL = throttle + pitchCorrection + rollCorrection;
  int motorBR = throttle + pitchCorrection - rollCorrection;

  motorFL = constrain(motorFL, 0, 255);
  motorFR = constrain(motorFR, 0, 255);
  motorBL = constrain(motorBL, 0, 255);
  motorBR = constrain(motorBR, 0, 255);

  portENTER_CRITICAL(&mux);

  bool allowOutput = armed &&
                     deviceConnected &&
                     imuOK &&
                     !resetRequested &&
                     millis() - lastCommandTime
                     <= COMMAND_TIMEOUT_MS;

  portEXIT_CRITICAL(&mux);

  if (allowOutput) {
    setMotors(motorFL, motorFR, motorBL, motorBR);
  } else {
    throttle = 0.0;
    resetPID();
    stopMotors();
  }
}

// ================= PWM INITIALIZATION =================

bool setupMotors() {
  pinMode(MOTOR_FL_PIN, OUTPUT);
  pinMode(MOTOR_FR_PIN, OUTPUT);
  pinMode(MOTOR_BL_PIN, OUTPUT);
  pinMode(MOTOR_BR_PIN, OUTPUT);

  digitalWrite(MOTOR_FL_PIN, LOW);
  digitalWrite(MOTOR_FR_PIN, LOW);
  digitalWrite(MOTOR_BL_PIN, LOW);
  digitalWrite(MOTOR_BR_PIN, LOW);

  bool flOK = ledcAttachChannel(
    MOTOR_FL_PIN, PWM_FREQ, PWM_RES, MOTOR_FL_CH
  );

  bool frOK = ledcAttachChannel(
    MOTOR_FR_PIN, PWM_FREQ, PWM_RES, MOTOR_FR_CH
  );

  bool blOK = ledcAttachChannel(
    MOTOR_BL_PIN, PWM_FREQ, PWM_RES, MOTOR_BL_CH
  );

  bool brOK = ledcAttachChannel(
    MOTOR_BR_PIN, PWM_FREQ, PWM_RES, MOTOR_BR_CH
  );

  stopMotors();

  return flOK && frOK && blOK && brOK;
}

// ================= BLE INITIALIZATION =================

void setupBLE() {
  BLEDevice::init(bleServerName);

  BLEServer *pServer = BLEDevice::createServer();

  pServer->setCallbacks(new MyServerCallbacks());

  BLEService *bleService =
    pServer->createService(SERVICE_UUID);

  controlCharacteristic =
    bleService->createCharacteristic(
      CHARACTERISTIC_UUID,
      BLECharacteristic::PROPERTY_WRITE
    );

  statusCharacteristic =
    bleService->createCharacteristic(
      STATUS_UUID,
      BLECharacteristic::PROPERTY_READ |
      BLECharacteristic::PROPERTY_NOTIFY
    );

  controlCharacteristic->setCallbacks(
    new CharacteristicsCallbacks()
  );

  statusCharacteristic->addDescriptor(new BLE2902());

  statusCharacteristic->setValue("0,0,0,0,0");

  bleService->start();

  BLEAdvertising *pAdvertising =
    pServer->getAdvertising();

  pAdvertising->addServiceUUID(SERVICE_UUID);
  pAdvertising->setScanResponse(true);
  pAdvertising->start();
}

// ================= SYSTEM SETUP =================

void setup() {
  Serial.begin(115200);

  bool motorsOK = setupMotors();

  Wire.begin(21, 22);

  mpu.initialize();

  imuOK = mpu.testConnection() && motorsOK;

  if (imuOK) {
    Serial.println("MPU6050 connected");

    mpu.setFullScaleAccelRange(MPU6050_ACCEL_FS_2);
    mpu.setFullScaleGyroRange(MPU6050_GYRO_FS_250);

    calibrateMPU();

    imuOK = mpu.testConnection();
  }

  if (!imuOK) {
    Serial.println("MPU6050/PWM failed - ARM blocked");
  }

  setupBLE();

  lastLoopTime = micros();

  Serial.println("Drone BLE controller ready");
}

// ================= MAIN LOOP =================

void loop() {
  unsigned long now = micros();

  float dt = (now - lastLoopTime) / 1000000.0;

  lastLoopTime = now;

  if (dt <= 0 || dt > 0.05) {
    dt = 0.004;
  }

  checkConnection();
  checkMPU();

  if (imuOK) {
    updateMPU(dt);
  }

  flightLoop(dt);

  static unsigned long lastStatus = 0;

  if (millis() - lastStatus >= 200) {
    lastStatus = millis();
    sendStatus();
  }

  delay(4);
}