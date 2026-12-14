\# ESP32 Mini Drone Concept – BLE Control \& Android Application



\*\*Project status: Work in Progress (WIP)\*\*



This project implements an experimental ESP32-based mini drone control system using an MPU6050 inertial sensor, four PWM-controlled DC motors, PID stabilization and a native Android application communicating through Bluetooth Low Energy (BLE).



The project is currently under development and has not yet been validated for flight.



\---



\## Installation



\### ESP32 Firmware



In Arduino IDE, open \*\*Tools → Board → Boards Manager\*\* and install:



\- ESP32 by Espressif Systems (version 3.x)



Select \*\*ESP32 Dev Module\*\* or the corresponding ESP32 board.



Install the MPU6050 library compatible with the `initialize()`, `testConnection()` and `getMotion6()` functions.



The Wire and BLE libraries are included with the ESP32 board package.



Open the Arduino sketch located in the `firmware` directory, select the appropriate COM port and upload the firmware.



\### Android Application



Install Android Studio and open the `android` directory as an existing project.



Allow Gradle to synchronize the project and install the required SDK components.



The application can be tested using an Android emulator in offline demo mode or installed on a physical Android device for BLE communication.



\---



\## System Overview



The system is divided into four main sections: sensor processing, flight stabilization, motor control and wireless communication.



The MPU6050 provides acceleration and angular velocity measurements. The ESP32 estimates the drone orientation using a complementary filter and calculates pitch and roll corrections through PID controllers.



The Android application transmits movement and throttle commands through BLE. These commands are combined with the stabilization corrections to generate individual PWM signals for the four motors.



\---



\## Hardware Components



\- ESP32 development board

\- MPU6050 inertial measurement unit

\- Four DC motors

\- Four N-channel MOSFETs

\- Four flyback diodes

\- Four 100 kΩ pull-down resistors

\- 3.7 V LiPo battery

\- Voltage converter for ESP32 power supply



\---



\## Hardware Wiring



\### MPU6050



The MPU6050 communicates with the ESP32 through the I2C interface.



| MPU6050 | ESP32  |

|---------|--------|

| VCC     | 3.3 V  |

| GND     | GND    |

| SDA     | GPIO21 |

| SCL     | GPIO22 |



\### Motor Connections



| Motor            | ESP32 GPIO |

|------------------|------------|

| Front Left (FL)  | GPIO19     |

| Front Right (FR) | GPIO17     |

| Back Left (BL)   | GPIO23     |

| Back Right (BR)  | GPIO15     |



The motors are powered by the LiPo battery and controlled through individual MOSFET switching circuits.



Each MOSFET gate is controlled by an ESP32 PWM output and connected to ground through a pull-down resistor. A flyback diode is connected in parallel with each motor to protect the switching circuit against inductive voltage spikes.



The ESP32 and motor power supply share a common ground.



\---



\## Project Structure



\- `firmware/` — ESP32 flight control firmware developed using Arduino IDE.

\- `android/` — Native Android control application developed using Java and Android Studio.

\- `README.md` — Project technical documentation.



\---



\## Bluetooth Low Energy Communication



The ESP32 operates as a BLE server, while the Android application operates as a BLE client.



\*\*Device name:\*\* AACIT\_DRONE



| BLE identifier           | UUID                                   |

|--------------------------|----------------------------------------|

| Service                  | `b7c9f5a1-6d2e-4f8b-9a13-2c4d5e6f7081` |

| Control characteristic   | `d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b63` |

| Telemetry characteristic | `d3a8c2f0-91b4-4e6a-8f25-7c9d1e0a4b64` |



The application transmits compact ASCII commands containing the complete control state.



Command format:



`C,pitch,roll,throttleDirection,throttleSpeed`



| Parameter          | Range             |

|--------------------|-------------------|

| Pitch              | -12° to +12°      |

| Roll               | -12° to +12°      |

| Throttle direction | -1, 0, 1          |

| Throttle speed     | 5–100 PWM units/s |

| Base throttle      | 0–220             |



Additional commands:



\- `A` — Arm the drone.

\- `X` — Stop and disarm the drone.

\- `P,R,kp,ki,kd` — Configure roll PID coefficients.

\- `P,P,kp,ki,kd` — Configure pitch PID coefficients.



Control commands are transmitted every 100 ms.



The ESP32 returns telemetry containing the arming state, throttle, pitch, roll and IMU status.



\---



\## Android Application



The Android application is developed using Java and the native Android SDK, without an external backend or additional cross-platform frameworks.



The current application includes:



\- Eight-direction virtual joystick.

\- Spring-return throttle control lever.

\- Adjustable throttle variation speed.

\- ARM and STOP buttons.

\- BLE device discovery and connection.

\- Real-time telemetry display.

\- Offline demonstration mode.



The directional joystick automatically returns to its neutral position when released.



The throttle lever increases or decreases the current motor power while held upwards or downwards. When released, the lever returns to its central position and maintains the current throttle value.



Directional movement and throttle adjustment can be controlled simultaneously.



The user interface is currently a preliminary prototype and will be redesigned during further development.



\---



\## Sensor Processing



The MPU6050 provides acceleration and angular velocity measurements on three axes.



During initialization, the ESP32 performs gyroscope calibration to estimate sensor offsets.



A complementary filter combines accelerometer and gyroscope measurements to estimate pitch and roll.



Complementary filter coefficients:



\- Gyroscope contribution: 98%

\- Accelerometer contribution: 2%



This approach combines the short-term responsiveness of the gyroscope with the long-term orientation reference provided by the accelerometer.



\---



\## PID Stabilization



Two independent PID controllers calculate stabilization corrections for pitch and roll.



The control error represents the difference between the requested orientation and the measured orientation.



`Error = Target angle - Measured angle`



The correction is calculated using proportional, integral and derivative components. The derivative component uses the measured angular velocity.



Initial controller parameters:



| Parameter | Pitch | Roll |

|-----------|-------|------|

| Kp        | 3.2   | 3.2  |

| Ki        | 0.0   | 0.0  |

| Kd        | 1.2   | 1.2  |



The firmware supports independent PID configuration through BLE while disarmed.



These parameters are preliminary and require physical testing and adjustment.



\---



\## Motor Control and PWM



The individual motor outputs are calculated by combining the base throttle with the pitch and roll stabilization corrections.



The ESP32 uses its LEDC peripheral to generate PWM signals.



| PWM parameter                 | Value                |

|-------------------------------|----------------------|

| Frequency                     | 20 kHz               |

| Resolution                    | 8-bit                |

| Output range                  | 0–255                |

| Maximum base throttle         | 220                  |

| Target control loop frequency | Approximately 250 Hz |



\---



\## Safety Mechanisms



The firmware includes the following preliminary safety mechanisms:



\- Motors disabled by default.

\- Explicit arming requirement.

\- Emergency STOP command.

\- Automatic disarming after BLE disconnection.

\- Communication timeout of 500 ms.

\- Motor activation blocked when MPU6050 initialization fails.

\- Motor output disabled when an MPU6050 connection failure is detected.

\- Limited throttle and stabilization correction values.



All initial hardware tests must be performed without propellers.



\---



\## Current Development Status



The project is currently an experimental prototype.



Implemented:



\- ESP32 BLE communication firmware.

\- Motor PWM control.

\- MPU6050 calibration and complementary filtering.

\- Pitch and roll PID controllers.

\- Native Android application prototype.

\- Offline demonstration mode.

\- Preliminary safety mechanisms.



Pending validation:



\- Complete BLE communication testing on physical hardware.

\- Motor response and sensor orientation verification.

\- PID parameter tuning.

\- Mechanical integration.

\- Flight stability testing.



\---



\## Future Improvements



\- Android user interface redesign.

\- PID configuration interface.

\- Improved flight stabilization.

\- Yaw stabilization.

\- Battery voltage monitoring.

\- Improved hardware protection.

\- Mechanical frame development.



\---



\## Important Notes



This project is intended for educational and experimental purposes.



The current firmware and Android application represent an early development stage and must not be considered a fully validated flight control system.

