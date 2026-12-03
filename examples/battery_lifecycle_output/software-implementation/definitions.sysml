package 'Lifecycle Software Implementation' {
    private import ScalarValues::*;

    private import 'Lifecycle Software Detailed Design'::*;

    enum def HeaterCommand {
        enum SAFE_OFF;
        enum HEAT;
        enum OFF;
        enum HOLD;
    }

    state def <'SM-GEN-HEATER-COMMAND'> SM_GEN_HEATER_COMMAND {
        attribute revision : Integer = 1;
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

    part def <'BUILD-BMS-THERMAL'> Battery_Thermal_C__20_Build {
        doc /* Battery Thermal C++20 Build */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    dependency SM_GEN_HEATER_COMMAND_entrypointRef_ENTRY_GENERATE_HEATER_COMMAND
        from SM_GEN_HEATER_COMMAND to generate_heater_command;

    dependency BUILD_BMS_THERMAL_cppImplementationRef_SM_GEN_HEATER_COMMAND
        from Battery_Thermal_C__20_Build to SM_GEN_HEATER_COMMAND;
}
