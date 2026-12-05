#pragma once

namespace BatteryLifecycle {

enum class SmGenHeaterCommandState { SAFE_OFF, HEAT, OFF, HOLD };

class SmGenHeaterCommandMachine {
public:
    SmGenHeaterCommandState step(double temperatureC, bool sensorValid);
    SmGenHeaterCommandState state() const noexcept {
        return state_;
    }
private:
    SmGenHeaterCommandState state_{SmGenHeaterCommandState::HOLD};
};

} // namespace BatteryLifecycle
