package 'Lifecycle Component Verification' {
    private import ScalarValues::*;

    private import 'Lifecycle System Requirements'::*;

    private import 'Lifecycle Software Detailed Design'::*;

    verification def <'TS-BMS-THERMAL'> Battery_Thermal_Component_Tests {
        doc /* Battery Thermal Component Tests */
        attribute revision : Integer = 1;
        objective {
            verify requirement : Battery_temperature_range;
        }
        attribute status : String = "active";
        perform action generate_heater_command_performed_2 : generate_heater_command;
        verification Low_temperature_requests_heat_in_suite : Low_temperature_requests_heat;
        verification Sensor_fault_requests_safe_off_in_suite : Sensor_fault_requests_safe_off;
    }

    verification def <'TC-LOW-TEMP'> Low_temperature_requests_heat {
        doc /* Low temperature requests heat */
        attribute revision : Integer = 1;
        attribute expectedOutcome : String = "HEAT";
        objective {
            verify requirement : Battery_temperature_range;
        }
        attribute status : String = "active";
        perform action generate_heater_command_performed_3 : generate_heater_command;
    }

    verification def <'TC-SENSOR-FAULT'> Sensor_fault_requests_safe_off {
        doc /* Sensor fault requests safe-off */
        attribute revision : Integer = 1;
        attribute expectedOutcome : String = "SAFE_OFF";
        objective {
            verify requirement : Sensor_fault_safe_off_REQ_SENSOR_FAULT;
        }
        attribute status : String = "active";
        perform action generate_heater_command_performed_4 : generate_heater_command;
    }

    verification Battery_Thermal_Component_Tests_usage : Battery_Thermal_Component_Tests;

    verification Low_temperature_requests_heat_usage : Low_temperature_requests_heat;

    verification Sensor_fault_requests_safe_off_usage : Sensor_fault_requests_safe_off;
}
