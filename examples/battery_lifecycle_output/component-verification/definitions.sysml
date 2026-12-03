package 'Lifecycle Component Verification' {
    private import ScalarValues::*;

    verification def TS_BMS_THERMAL {
        doc /* Battery Thermal Component Tests */
        attribute id : String = "TS-BMS-THERMAL";
        attribute name : String = "Battery Thermal Component Tests";
        attribute revision : Integer = 1;
        attribute requirementRef : String = "REQ-TEMP-RANGE";
        attribute entrypointRef : String = "ENTRY-GENERATE-HEATER-COMMAND";
        attribute status : String = "active";
    }

    verification def TC_LOW_TEMP {
        doc /* Low temperature requests heat */
        attribute id : String = "TC-LOW-TEMP";
        attribute name : String = "Low temperature requests heat";
        attribute revision : Integer = 1;
        attribute requirementRef : String = "REQ-TEMP-RANGE";
        attribute entrypointRef : String = "ENTRY-GENERATE-HEATER-COMMAND";
        attribute testSuiteRef : String = "TS-BMS-THERMAL";
        attribute expected : String = "HEAT";
        attribute status : String = "active";
    }

    verification def TC_SENSOR_FAULT {
        doc /* Sensor fault requests safe-off */
        attribute id : String = "TC-SENSOR-FAULT";
        attribute name : String = "Sensor fault requests safe-off";
        attribute revision : Integer = 1;
        attribute requirementRef : String = "REQ-SENSOR-FAULT";
        attribute entrypointRef : String = "ENTRY-GENERATE-HEATER-COMMAND";
        attribute testSuiteRef : String = "TS-BMS-THERMAL";
        attribute expected : String = "SAFE_OFF";
        attribute status : String = "active";
    }
}
