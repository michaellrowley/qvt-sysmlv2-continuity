package 'Lifecycle System Requirements' {
    private import ScalarValues::*;

    requirement def REQ_TEMP_RANGE {
        doc /* Battery temperature range */
        doc /* Keep battery temperature between 20 C and 30 C. */
        attribute id : String = "REQ-TEMP-RANGE";
        attribute name : String = "Battery temperature range";
        attribute revision : Integer = 1;
        attribute conopsRef : String = "CONOPS-BMS-THERMAL";
        attribute domainRef : String = "DOMAIN-BMS";
        attribute statement : String = "Keep battery temperature between 20 C and 30 C.";
        attribute status : String = "active";
        attribute temperatureC : Real;
        require constraint {
            temperatureC >= 20.0 and temperatureC <= 30.0
        }
    }

    requirement def REQ_SENSOR_FAULT {
        doc /* Sensor fault safe-off */
        doc /* Enter safe-off when a temperature sensor fault is detected. */
        attribute id : String = "REQ-SENSOR-FAULT";
        attribute name : String = "Sensor fault safe-off";
        attribute revision : Integer = 1;
        attribute conopsRef : String = "CONOPS-BMS-THERMAL";
        attribute domainRef : String = "DOMAIN-BMS";
        attribute statement : String = "Enter safe-off when a temperature sensor fault is detected.";
        attribute status : String = "active";
        attribute sensorValid : Boolean;
        attribute heaterCommand : String;
        require constraint {
            not sensorValid implies heaterCommand == "SAFE_OFF"
        }
    }
}
