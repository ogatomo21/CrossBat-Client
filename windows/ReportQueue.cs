using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace CrossBat;

internal sealed class ReportQueue {
    internal sealed record State(string Device, HashSet<string> Fields, List<JsonObject> Rows);
    readonly string path;
    readonly byte[] entropy;
    State? state;

    public static string FilePath(string folder) => Path.Combine(folder, "reports.bin");

    public ReportQueue(string folder, string host, string token) {
        path = FilePath(folder);
        entropy = SHA256.HashData(Encoding.UTF8.GetBytes("CrossBat/reports/v1\n" + host + "\n" + token));
        if (!File.Exists(path)) return;
        var clear = ProtectedData.Unprotect(File.ReadAllBytes(path), entropy, DataProtectionScope.CurrentUser);
        try {
            state = JsonSerializer.Deserialize(clear, PersistedJson.Default.ReportQueueState) ?? throw new InvalidDataException();
        } finally { CryptographicOperations.ZeroMemory(clear); }
    }

    public int Count => state?.Rows.Count ?? 0;
    public IReadOnlySet<string>? Fields => state?.Fields;

    // Only ciphertext reaches the temporary file. Commit in-memory changes after replacement.
    void Commit(State next) {
        var clear = JsonSerializer.SerializeToUtf8Bytes(next, PersistedJson.Default.ReportQueueState);
        byte[] encrypted;
        try {
            encrypted = ProtectedData.Protect(clear, entropy, DataProtectionScope.CurrentUser);
        } finally { CryptographicOperations.ZeroMemory(clear); }
        var temp = path + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try {
            File.WriteAllBytes(temp, encrypted);
            File.Move(temp, path, true);
            state = next;
        } finally { File.Delete(temp); }
    }

    public void Clear() {
        File.Delete(path);
        state = null;
    }

    public bool Configure(string device, HashSet<string> fields, bool resampling = false) {
        if (state?.Device == device && state.Fields.SetEquals(fields)) return false;
        var next = new State(device, new(fields), []);
        if (state?.Device == device) {
            foreach (var old in state.Rows.SkipLast(resampling ? 1 : 0)) {
                var row = (JsonObject)old.DeepClone();
                foreach (var key in row.Select(p => p.Key).ToArray())
                    if (key is not ("eventId" or "measuredAt") && !fields.Contains(key)) row.Remove(key);
                if (!fields.Any(row.ContainsKey)) continue;
                if (fields.Contains("level") && !row.ContainsKey("level")) row["level"] = null;
                next.Rows.Add(row);
            }
        }
        Commit(next);
        return true;
    }

    public void Trim(DateTime utcNow) {
        if (state == null || Count == 0) return;
        var cutoff = utcNow.AddHours(-24);
        var rows = state.Rows.Where(r => r["measuredAt"]!.GetValue<DateTime>() > cutoff).ToList();
        if (rows.Count != Count) Commit(state with { Rows = rows });
    }

    public void Enqueue(JsonObject row) {
        if (state == null) throw new InvalidOperationException();
        var rows = state.Rows.TakeLast(99).ToList();
        rows.Add(row);
        Commit(state with { Rows = rows });
    }

    public async Task Flush(Func<JsonObject, Task> send) {
        // Limit bursts on reconnect. A lost acknowledgment reuses the same eventId.
        for (int i = 0; i < 10 && state != null && Count > 0; i++) {
            await send(state.Rows[0]);
            Commit(state with { Rows = state.Rows.Skip(1).ToList() });
        }
    }
}
