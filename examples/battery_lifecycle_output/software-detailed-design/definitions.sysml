package 'Lifecycle Software Detailed Design' {
    private import ScalarValues::*;

    action def ENTRY_GENERATE_HEATER_COMMAND {
        doc /* generate_heater_command */
        attribute id : String = "ENTRY-GENERATE-HEATER-COMMAND";
        attribute name : String = "generate_heater_command";
        attribute revision : Integer = 1;
        attribute requirementRef : String = "REQ-TEMP-RANGE";
        attribute behaviorRef : String = "BEH-HEATER-CONTROL";
        attribute signature : String = "generate_heater_command(temperatureC: Real, sensorValid: Boolean): HeaterCommand";
        attribute status : String = "active";
    }
}
