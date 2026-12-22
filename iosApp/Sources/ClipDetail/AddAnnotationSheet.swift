import SwiftUI
import Shared

/// Picks one label for a note and takes its body. Labels are made on the Labels
/// screen and nowhere else: a label carries a scope now (see `LabelUsage`), and
/// this sheet has no room to ask about one - so a label created here would have
/// its scope guessed on the owner's behalf. `labels` is already the clip-scoped
/// subset when this is presented.
struct AddAnnotationSheet: View {
    let labels: [AnnotationLabel]
    let onAdd: (AnnotationLabel?, String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var selected: AnnotationLabel? = nil
    @State private var body_ = ""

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
            HStack(spacing: 12) {
                Button("Cancel") { dismiss() }
                    .buttonStyle(SecondaryPillButtonStyle())
                Button("Add") {
                    onAdd(selected, body_)
                    dismiss()
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(selected == nil && body_.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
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
