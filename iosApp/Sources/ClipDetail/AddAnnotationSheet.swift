import SwiftUI
import Shared

/// Picks one label for a note and takes its body. Labels are made on the Labels
/// screen and nowhere else: a label carries a scope now (see `LabelUsage`), and
/// this sheet has no room to ask about one - so a label created here would have
/// its scope guessed on the owner's behalf. `labels` is already the clip-scoped
/// subset when this is presented.
///
/// Stays open on the text until the note is saved, so one that could not be saved
/// is still there to be added again.
struct AddAnnotationSheet: View {
    let labels: [AnnotationLabel]
    /// Saves the note: nil once it is in, or the sentence saying why not.
    let onAdd: (AnnotationLabel?, String) async -> String?

    @Environment(\.dismiss) private var dismiss
    @State private var selected: AnnotationLabel? = nil
    @State private var body_ = ""
    @State private var saving = false
    @State private var problem: String? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            if Courtside.enabled {
                CourtsideHeading(title: "Add note", icon: "square.and.pencil")
            } else {
                Text("Add note")
                    .volleyaType(VolleyaType.headlineMedium)
                    .foregroundStyle(Volleya.textHeading)
                    .accessibilityAddTraits(.isHeader)
            }
            if !labels.isEmpty {
                ChipFlow(spacing: 8, rowSpacing: 2) {
                    ForEach(labels, id: \.id) { label in
                        chip(label)
                    }
                }
            }
            VolleyaTextField(selected == nil ? "Note" : "Note (optional)", text: $body_, minLines: 3)
                .disabled(saving)
            if let problem { ErrorBanner(message: problem) }
            HStack(spacing: 12) {
                Button("Cancel") { dismiss() }
                    .buttonStyle(SecondaryPillButtonStyle())
                Button { add() } label: {
                    HStack(spacing: 8) {
                        if saving { ProgressView().tint(Volleya.onAccent).controlSize(.small) }
                        Text("Add")
                    }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(saving || (selected == nil && body_.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
            }
            .padding(.top, 8)
        }
        .padding(.horizontal, VolleyaGutter.page)
        .padding(.top, 24)
        .padding(.bottom, 16)
        .sizedToContentSheet(defaultHeight: 380, expandable: true)
        .presentationDragIndicator(.visible)
        .presentationBackground(Volleya.bgSecondary)
    }

    private func add() {
        saving = true
        Task {
            problem = await onAdd(selected, body_)
            saving = false
            if problem == nil { dismiss() }
        }
    }

    private func chip(_ label: AnnotationLabel) -> some View {
        let isSelected = selected?.id == label.id
        return Button {
            selected = isSelected ? nil : label   // tapping selected chip deselects
        } label: {
            Text(label.name)
                .volleyaType(VolleyaType.labelMedium)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .multilineTextAlignment(.center)
                .background(Capsule().fill(isSelected ? Volleya.accent : (Courtside.enabled ? Volleya.bgRaised : Volleya.bgTertiary)))
                .overlay(Capsule().strokeBorder(isSelected ? .clear : Volleya.borderSecondary))
                .foregroundStyle(isSelected ? Volleya.onAccent : Volleya.text)
                .frame(minHeight: VolleyaTarget.minimum)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

/// What the sheet is up for: a note at the moment + was tapped, wherever the video
/// has got to by the time the note is written.
struct AddSheetItem: Identifiable {
    let timestamp: Float
    let id = UUID()
}
