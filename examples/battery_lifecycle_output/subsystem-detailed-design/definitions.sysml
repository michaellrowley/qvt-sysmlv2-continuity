package 'Lifecycle Subsystem Detailed Design' {
    private import ScalarValues::*;

    action def BEH_HEATER_CONTROL {
        doc /* Heater state behavior */
        attribute id : String = "BEH-HEATER-CONTROL";
        attribute name : String = "Heater state behavior";
        attribute revision : Integer = 1;
        attribute requirementRef : String = "REQ-TEMP-RANGE";
        attribute status : String = "active";
    }
}
