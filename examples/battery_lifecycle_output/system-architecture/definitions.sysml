package 'Lifecycle System Architecture' {
    private import ScalarValues::*;

    part def DOMAIN_BMS {
        doc /* Battery Management System */
        attribute id : String = "DOMAIN-BMS";
        attribute name : String = "Battery Management System";
        attribute revision : Integer = 1;
        attribute conopsRef : String = "CONOPS-BMS-THERMAL";
        attribute status : String = "active";
    }

    part def SUB_THERMAL {
        doc /* Battery Thermal Control */
        attribute id : String = "SUB-THERMAL";
        attribute name : String = "Battery Thermal Control";
        attribute revision : Integer = 1;
        attribute domainRef : String = "DOMAIN-BMS";
        attribute status : String = "active";
    }
}
