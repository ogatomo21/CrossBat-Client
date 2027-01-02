using System.Text.Json.Serialization;
namespace CrossBat;
[JsonSerializable(typeof(BatteryAlerts.State),TypeInfoPropertyName="BatteryAlertsState")]
[JsonSerializable(typeof(ReportQueue.State),TypeInfoPropertyName="ReportQueueState")]
internal partial class PersistedJson : JsonSerializerContext {}
[JsonSourceGenerationOptions(PropertyNamingPolicy=JsonKnownNamingPolicy.CamelCase, PropertyNameCaseInsensitive=true, NumberHandling=JsonNumberHandling.AllowReadingFromString)]
[JsonSerializable(typeof(Updates.Manifest))]
[JsonSerializable(typeof(Updates.Release))]
internal partial class UpdateJson : JsonSerializerContext {}
