import ActivityKit
import SwiftUI
import WidgetKit

struct ZoroTaskAttributes: ActivityAttributes {
    public struct ContentState: Codable, Hashable {
        var statusLine: String
        var stepCount: Int
        var isRunning: Bool
    }
    var instruction: String
}

/// Lock Screen & Dynamic Island Live Activity for Zoro Companion tasks.
struct ZoroLiveActivityWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: ZoroTaskAttributes.self) { context in
            HStack(spacing: 12) {
                Image(systemName: context.state.isRunning ? "sparkles" : "checkmark.circle.fill")
                    .font(.title3)
                VStack(alignment: .leading, spacing: 2) {
                    Text(context.attributes.instruction)
                        .font(.headline)
                        .lineLimit(1)
                    Text(context.state.statusLine)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
                Spacer()
                Text("\(context.state.stepCount) steps")
                    .font(.system(.caption, design: .monospaced))
            }
            .padding()
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Text("Zoro").font(.system(.headline, design: .serif))
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text("\(context.state.stepCount) steps").font(.system(.caption, design: .monospaced))
                }
                DynamicIslandExpandedRegion(.bottom) {
                    Text(context.state.statusLine).font(.caption).lineLimit(2)
                }
            } compactLeading: {
                Text("Z").font(.system(.caption, design: .serif)).bold()
            } compactTrailing: {
                Text("\(context.state.stepCount)").font(.system(.caption2, design: .monospaced))
            } minimal: {
                Text("Z").font(.system(.caption2, design: .serif))
            }
        }
    }
}
