import AVKit
import SwiftUI
import Shared
import UIKit

struct ClipDetailView: View {
    let rally: RallyApp
    let clipId: String
    @State private var model: ClipDetailModel?
    @State private var addSheet: AddSheetItem? = nil
    @State private var deleteTarget: RallyAnnotation? = nil

    var body: some View {
        Group {
            if let model {
                content(model)
            } else {
                LoadingView()
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            // The chrome indicator, on every bar androidApp puts it on. See
            // `BackgroundWorkAction`.
            ToolbarItem(placement: .topBarTrailing) { BackgroundWorkAction() }
        }
        .onDisappear { model?.player?.pause() }
        .task {
            let isInitial = model == nil
            let m = model ?? ClipDetailModel(rally: rally, clipId: clipId)
            model = m
            await withTaskGroup(of: Void.self) { group in
                group.addTask { await m.observeLabels() }
                group.addTask { await m.refreshLabels() }
                if isInitial {
                    group.addTask { await m.load() }
                }
            }
        }
    }

    @ViewBuilder
    private func content(_ model: ClipDetailModel) -> some View {
        // The player and the title pinned, the notes scrolling under them, or
        // all of it as one scroll where that leaves the notes no room: the
        // player keeps its own height, so at a large text size the list had
        // none left. The notes take the title's 16pt inset.
        PlayerNotesLayout(notes: model.annotations, id: \.id, rowInsets: Self.noteInsets) {
            head(model)
        } row: { annotation in
            annotationRow(annotation, model: model)
        }
        // The page's own colour, as the Match section draws it. The notes list
        // is clear, so without this the page showed the system background,
        // which in dark is pure black against the palette's near-black.
        .background(Volleya.bg)
        .sheet(item: $addSheet) { item in
            AddAnnotationSheet(
                labels: model.labels,
                onAdd: { label, body in
                    let problem = await model.saveNote(label: label, body: body, atSeconds: item.timestamp)
                    // Closed meanwhile: only the page under it is left to say so.
                    if addSheet?.id != item.id, let problem { model.actionError = problem }
                    return problem
                }
            )
        }
        .alert("Delete note?", isPresented: Binding(
            get: { deleteTarget != nil },
            set: { if !$0 { deleteTarget = nil } }
        )) {
            Button("Cancel", role: .cancel) { deleteTarget = nil }
            Button("Delete", role: .destructive) {
                if let target = deleteTarget {
                    Task { await model.delete(id: target.id) }
                }
                deleteTarget = nil
            }
        }
    }

    /// A note row's insets: the title's 16 either side, and UIKit's own cell
    /// margin above and below, which is what the list gave these rows before.
    private static let noteInsets = EdgeInsets(top: 11, leading: 16, bottom: 11, trailing: 16)

    /// The player, the load error, the title with the owner's add, and the
    /// last action's error.
    @ViewBuilder
    private func head(_ model: ClipDetailModel) -> some View {
        // The card takes the video's own ratio rather than a share of the
        // screen: the mock sizes it that way, and the 60% slab this replaced
        // letterboxed a 16:9 clip with black above and below it.
        VolleyaPlayer(
            player: model.player,
            prefs: rally.playbackPrefs,
            step: { model.stepFrames($0) },
            // Tagging is the owner's, like the "+" beside the title: a viewer
            // of a shared match gets no chips rather than chips that do nothing.
            labels: model.isOwner ? model.labels : [],
            onTag: model.isOwner ? { label, positionMs in
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                Task { await model.addQuickTag(label: label, positionMs: positionMs) }
            } : nil,
            tagError: model.actionError,
            allowsFullscreen: true
        )
        .padding(.top, 8)
        .padding(.bottom, 8)

        if let error = model.error {
            VStack(spacing: 8) {
                ErrorBanner(message: error)
                Button("Retry") { Task { await model.retry() } }
                    .buttonStyle(PrimaryButtonStyle())
                    .frame(maxWidth: 160)
            }
            .padding(16)
        }

        HStack {
            if Courtside.enabled { CourtsideGlyph(symbol: "play.rectangle") }
            Text(model.displayTitle ?? "")
                .volleyaType(VolleyaType.headlineMedium)
                .foregroundStyle(Volleya.textHeading)
            Spacer()
            if model.isOwner {
                Button {
                    addSheet = AddSheetItem(timestamp: model.currentTimeSeconds())
                } label: {
                    Image(systemName: "plus")
                        .foregroundStyle(Courtside.enabled ? Volleya.onAccent : Color.accentColor)
                        .frame(width: 38, height: 38)
                        .background(Courtside.enabled ? Courtside.accent : .clear, in: Circle())
                        .frame(minWidth: VolleyaTarget.minimum, minHeight: VolleyaTarget.minimum)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel("Add note")
            }
        }
        .padding(16)

        if let actionError = model.actionError {
            // In line with the title row's 16 above it.
            ErrorBanner(message: actionError)
                .padding(.horizontal, 16)
        }
    }

    private func annotationRow(_ annotation: RallyAnnotation, model: ClipDetailModel) -> some View {
        HStack(spacing: 12) {
            Text(formatTimestamp(annotation.timestampSeconds))
                .volleyaType(VolleyaType.bodySmall, monospacedDigit: true)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .foregroundStyle(Courtside.enabled ? Courtside.accent : Volleya.textSecondary)
                .padding(Courtside.enabled ? 8 : 0)
                .background(Courtside.enabled ? Courtside.accent.opacity(0.10) : .clear, in: Capsule())
            VStack(alignment: .leading, spacing: 4) {
                if let name = annotation.labelName {
                    LabelBadge(name: name, colorKey: annotation.labelColor)
                }
                if !annotation.body.isEmpty {
                    Text(annotation.body)
                        .volleyaType(VolleyaType.titleMedium)
                        .foregroundStyle(Volleya.text)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if model.isOwner {
                Button {
                    deleteTarget = annotation
                } label: {
                    Image(systemName: "trash")
                        .frame(minWidth: VolleyaTarget.minimum, minHeight: VolleyaTarget.minimum)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.borderless)
                .accessibilityLabel("Delete note")
            }
        }
        .courtsidePanel(inset: 10)
        .contentShape(Rectangle())
        .onTapGesture { model.seek(to: annotation.timestampSeconds) }
    }
}

/// "m:ss" — matches Android formatTimestamp.
func formatTimestamp(_ seconds: Float) -> String {
    let total = Int(seconds)
    return String(format: "%d:%02d", total / 60, total % 60)
}
