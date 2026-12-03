package 'Lifecycle Software Implementation' {
    private import ScalarValues::*;

    enum def HeaterCommand {
        enum SAFE_OFF;
        enum HEAT;
        enum OFF;
        enum HOLD;
    }

    state def SM_GEN_HEATER_COMMAND {
        attribute id : String = "SM-GEN-HEATER-COMMAND";
        attribute revision : Integer = 1;
        attribute entrypointRef : String = "ENTRY-GENERATE-HEATER-COMMAND";
        attribute implementationLanguage : String = "c++20";
        attribute functionName : String = "generate_heater_command";
        attribute status : String = "active";
        in attribute temperatureC : Real;
        in attribute sensorValid : Boolean;
        out attribute result : HeaterCommand;
        state SAFE_OFF;
        state HEAT;
        state OFF;
        state HOLD;
        entry; then HOLD;
        transition first SAFE_OFF if not sensorValid then SAFE_OFF;
        transition first SAFE_OFF if temperatureC < 24.0 then HEAT;
        transition first SAFE_OFF if temperatureC > 26.0 then OFF;
        transition first SAFE_OFF if temperatureC >= 24.0 and temperatureC <= 26.0 then HOLD;
        transition first HEAT if not sensorValid then SAFE_OFF;
        transition first HEAT if temperatureC > 26.0 then OFF;
        transition first HEAT if temperatureC >= 24.0 and temperatureC <= 26.0 then HOLD;
        transition first OFF if not sensorValid then SAFE_OFF;
        transition first OFF if temperatureC < 24.0 then HEAT;
        transition first OFF if temperatureC >= 24.0 and temperatureC <= 26.0 then HOLD;
        transition first HOLD if not sensorValid then SAFE_OFF;
        transition first HOLD if temperatureC < 24.0 then HEAT;
        transition first HOLD if temperatureC > 26.0 then OFF;
    }

    part def BUILD_BMS_THERMAL {
        doc /* Battery Thermal C++20 Build */
        attribute id : String = "BUILD-BMS-THERMAL";
        attribute name : String = "Battery Thermal C++20 Build";
        attribute revision : Integer = 1;
        attribute cppImplementationRef : String = "SM-GEN-HEATER-COMMAND";
        attribute status : String = "active";
    }
}
