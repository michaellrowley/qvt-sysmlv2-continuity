package 'Lifecycle Software Implementation' {
    private import ScalarValues::*;

    private import 'Lifecycle Subsystem Detailed Design'::*;

    enum def SmGenHeaterCommandState {
        enum SAFE_OFF;
        enum HEAT;
        enum OFF;
        enum HOLD;
    }

    metadata def LifecycleStateMachineBehaviorReference;

    state def <'SM-GEN-HEATER-COMMAND'> SM_GEN_HEATER_COMMAND {
        attribute revision : Integer = 1;
        attribute implementationLanguage : String = "c++20";
        attribute status : String = "active";
        in attribute temperatureC : Real;
        in attribute sensorValid : Boolean;
        out attribute result : SmGenHeaterCommandState;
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

    part Battery_Thermal_C__20_Build_instance : Battery_Thermal_C__20_Build;

    state SM_GEN_HEATER_COMMAND_allocation_source_BUILD_BMS_THERMAL : SM_GEN_HEATER_COMMAND;

    metadata <'SM-GEN-HEATER-COMMAND_behaviorRef_BEH-HEATER-CONTROL'> SM_GEN_HEATER_COMMAND_behaviorRef_BEH_HEATER_CONTROL : LifecycleStateMachineBehaviorReference about SM_GEN_HEATER_COMMAND, Heater_state_behavior;

    allocation BUILD_BMS_THERMAL_allocation_SM_GEN_HEATER_COMMAND_to_BUILD_BMS_THERMAL allocate SM_GEN_HEATER_COMMAND_allocation_source_BUILD_BMS_THERMAL to Battery_Thermal_C__20_Build_instance;
}
