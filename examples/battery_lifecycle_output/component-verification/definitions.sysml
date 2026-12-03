package 'Lifecycle Component Verification' {
    private import ScalarValues::*;

    private import 'Lifecycle System Requirements'::*;

    private import 'Lifecycle Software Detailed Design'::*;

    verification def <'TS-BMS-THERMAL'> Battery_Thermal_Component_Tests {
        doc /* Battery Thermal Component Tests */
        attribute revision : Integer = 1;
        attribute status : String = "active";
    }

    verification def <'TC-LOW-TEMP'> Low_temperature_requests_heat {
        doc /* Low temperature requests heat */
        attribute revision : Integer = 1;
        attribute expected : String = "HEAT";
        attribute status : String = "active";
    }

    verification def <'TC-SENSOR-FAULT'> Sensor_fault_requests_safe_off {
        doc /* Sensor fault requests safe-off */
        attribute revision : Integer = 1;
        attribute expected : String = "SAFE_OFF";
        attribute status : String = "active";
    }

    dependency TS_BMS_THERMAL_requirementRef_REQ_TEMP_RANGE
        from Battery_Thermal_Component_Tests to Battery_temperature_range;

    dependency TS_BMS_THERMAL_entrypointRef_ENTRY_GENERATE_HEATER_COMMAND
        from Battery_Thermal_Component_Tests to generate_heater_command;

    dependency TC_LOW_TEMP_requirementRef_REQ_TEMP_RANGE
        from Low_temperature_requests_heat to Battery_temperature_range;

    dependency TC_LOW_TEMP_entrypointRef_ENTRY_GENERATE_HEATER_COMMAND
        from Low_temperature_requests_heat to generate_heater_command;

    dependency TC_LOW_TEMP_testSuiteRef_TS_BMS_THERMAL
        from Low_temperature_requests_heat to Battery_Thermal_Component_Tests;

    dependency TC_SENSOR_FAULT_requirementRef_REQ_SENSOR_FAULT
        from Sensor_fault_requests_safe_off to Sensor_fault_safe_off_REQ_SENSOR_FAULT;

    dependency TC_SENSOR_FAULT_entrypointRef_ENTRY_GENERATE_HEATER_COMMAND
        from Sensor_fault_requests_safe_off to generate_heater_command;

    dependency TC_SENSOR_FAULT_testSuiteRef_TS_BMS_THERMAL
        from Sensor_fault_requests_safe_off to Battery_Thermal_Component_Tests;
}
