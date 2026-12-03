#pragma once

namespace BatteryLifecycle {

enum class HeaterCommand { SAFE_OFF, HEAT, OFF, HOLD };

class HeaterCommandMachine {
public:
    HeaterCommand generate_heater_command(double temperatureC, bool sensorValid);
    HeaterCommand state() const noexcept {
        return state_;
    }
private:
    HeaterCommand state_{HeaterCommand::HOLD};
};

} // namespace BatteryLifecycle
