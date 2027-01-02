import Foundation
import IOKit.ps
import CrossBatCore

enum Battery {
    static func read() -> BatterySample? {
        guard let snapshot = IOPSCopyPowerSourcesInfo()?.takeRetainedValue(),
              let sources = IOPSCopyPowerSourcesList(snapshot)?.takeRetainedValue() as? [CFTypeRef] else { return nil }
        for source in sources {
            guard let description = IOPSGetPowerSourceDescription(snapshot, source)?.takeUnretainedValue() as? [String: Any],
                  description[kIOPSTypeKey] as? String == kIOPSInternalBatteryType,
                  let current = description[kIOPSCurrentCapacityKey] as? Int,
                  let maximum = description[kIOPSMaxCapacityKey] as? Int,
                  maximum > 0, current >= 0, current <= maximum else { continue }
            let level = Int((Double(current) / Double(maximum) * 100).rounded())
            let power = description[kIOPSPowerSourceStateKey] as? String
            let plugged: Bool? = power == kIOPSACPowerValue ? true : power == kIOPSBatteryPowerValue ? false : nil
            let charging = description[kIOPSIsChargingKey] as? Bool == true
            let state = charging ? "charging" : plugged == false ? "discharging" :
                plugged == true && level == 100 ? "full" : plugged == true ? "not_charging" : "unknown"
            return BatterySample(level: level, plugged: plugged, status: state)
        }
        return nil // no fabricated battery on a desktop or unsupported power source
    }
}