package 'Lifecycle Software Detailed Design' {
    private import ScalarValues::*;

    private import 'Lifecycle Software Implementation'::*;

    private import 'Lifecycle System Requirements'::*;

    private import 'Lifecycle Subsystem Detailed Design'::*;

    action def <'ENTRY-GENERATE-HEATER-COMMAND'> generate_heater_command {
        doc /* generate_heater_command */
        attribute revision : Integer = 1;
        in attribute temperatureC : Real;
        in attribute sensorValid : Boolean;
        out attribute result : HeaterCommand;
        attribute status : String = "active";
        perform action Heater_state_behavior_performed : Heater_state_behavior;
    }

    action generate_heater_command_usage : generate_heater_command;

    satisfy requirement ENTRY_GENERATE_HEATER_COMMAND_satisfies_REQ_TEMP_RANGE : Battery_temperature_range by generate_heater_command_usage;
}
