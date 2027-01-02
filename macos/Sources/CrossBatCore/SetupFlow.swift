public enum SetupStep: String, Equatable, Sendable {
    case welcome, browser, account, device, notifications, complete
}
public enum SetupFlow {
    public static func initial(session: SessionState?) -> SetupStep? {
        guard let session else { return .welcome }
        // Only new sessions explicitly marked incomplete resume setup.
        return session.setupCompleted == false ? .account : nil
    }
    public static func afterAccount(ready: Bool) -> SetupStep { ready ? .device : .account }
    public static func afterDevice(linked: Bool, hasBattery: Bool, viewingOnly: Bool) -> SetupStep {
        linked || !hasBattery || viewingOnly ? .notifications : .device
    }
    public static func previous(_ step: SetupStep) -> SetupStep? {
        switch step {
        case .welcome, .account: return nil
        case .browser: return .welcome
        case .device: return .account
        case .notifications: return .device
        case .complete: return .notifications
        }
    }
}