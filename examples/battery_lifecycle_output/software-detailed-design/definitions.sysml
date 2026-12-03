package 'Lifecycle Software Detailed Design' {
    private import ScalarValues::*;

    private import 'Lifecycle System Requirements'::*;

    private import 'Lifecycle Subsystem Detailed Design'::*;

    action def <'ENTRY-GENERATE-HEATER-COMMAND'> generate_heater_command {
        doc /* generate_heater_command */
        attribute revision : Integer = 1;
        attribute signature : String = "generate_heater_command(temperatureC: Real, sensorValid: Boolean): HeaterCommand";
        attribute status : String = "active";
    }

    dependency ENTRY_GENERATE_HEATER_COMMAND_requirementRef_REQ_TEMP_RANGE
        from generate_heater_command to Battery_temperature_range;

    dependency ENTRY_GENERATE_HEATER_COMMAND_behaviorRef_BEH_HEATER_CONTROL
        from generate_heater_command to Heater_state_behavior;
}
