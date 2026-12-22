import Foundation
import Shared

/// Observes `PlayerAccessRepository` for both coach-side access states and
/// player-side linked profiles. Mirrors androidApp's `PlayerAccessViewModel`.
@Observable @MainActor
final class PlayerAccessModel {
    private let repo: PlayerAccessRepository

    private(set) var accessByPlayerId: [String: PlayerAccessState]
    private(set) var linkedProfiles: [LinkedPlayerProfile]
    private(set) var linkedProfilesLoaded: Bool
    private(set) var busyPlayerId: String? = nil
    var errorMessage: String? = nil

    init(repo: PlayerAccessRepository) {
        self.repo = repo
        self.accessByPlayerId = repo.accessByPlayerId.value
        self.linkedProfiles = repo.linkedProfiles.value
        self.linkedProfilesLoaded = repo.linkedProfilesLoaded.value.boolValue
    }

    convenience init(rally: RallyApp) {
        self.init(repo: rally.playerAccess)
    }

    func observe() async {
        await withTaskGroup(of: Void.self) { group in
            group.addTask { @MainActor [weak self] in
                guard let self else { return }
                for await map in self.repo.accessByPlayerId {
                    self.accessByPlayerId = map
                }
            }
            group.addTask { @MainActor [weak self] in
                guard let self else { return }
                for await profiles in self.repo.linkedProfiles {
                    self.linkedProfiles = profiles
                }
            }
            group.addTask { @MainActor [weak self] in
                guard let self else { return }
                for await loaded in self.repo.linkedProfilesLoaded {
                    self.linkedProfilesLoaded = loaded.boolValue
                }
            }
        }
    }

    func refreshAccessStates() async {
        _ = try? await SwiftInteropKt.refreshAccessStatesOrMessage(repo)
    }

    func refreshLinkedProfiles() async {
        _ = try? await SwiftInteropKt.refreshLinkedProfilesOrMessage(repo)
    }

    /// Resolves tapping the invite action on a player's profile without
    /// silently revoking a live pending code whose plaintext was stripped from
    /// the cold-start cache. Returns `true` when an active invite code is ready
    /// to display in `PlayerInviteSheet`.
    static func resolveOpenInvite(
        currentState: @MainActor () -> PlayerAccessState?,
        refreshAccessStates: @MainActor () async -> String?,
        createInvite: @MainActor () async -> CreatedInvite?,
        onError: @MainActor (String) -> Void
    ) async -> Bool {
        let current = currentState()
        if current?.status == .pending,
           let code = current?.pendingCode,
           !code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        if current?.status == .linked {
            return false
        }
        if current?.status == .pending {
            if let refreshError = await refreshAccessStates() {
                onError(refreshError)
                return false
            }
            let refreshed = currentState()
            if refreshed?.status == .pending,
               let code = refreshed?.pendingCode,
               !code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return true
            }
            if refreshed?.status == .linked {
                return false
            }
            guard refreshed == nil || refreshed?.status == .uninvited else {
                onError(PlayerInviteCopy.shared.errorMessage(kind: .unknown))
                return false
            }
        }
        return await createInvite() != nil
    }

    /// Ensures a live pending invite code is available for `playerId` before
    /// showing the invite sheet (see `resolveOpenInvite`).
    func openInvite(playerId: String) async -> Bool {
        let current = accessByPlayerId[playerId] ?? repo.accessByPlayerId.value[playerId]
        if current?.status == .pending,
           let code = current?.pendingCode,
           !code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return true
        }
        if current?.status == .linked {
            return false
        }
        busyPlayerId = playerId
        defer { if busyPlayerId == playerId { busyPlayerId = nil } }
        return await Self.resolveOpenInvite(
            currentState: { self.accessByPlayerId[playerId] ?? self.repo.accessByPlayerId.value[playerId] },
            refreshAccessStates: {
                do {
                    let message = try await SwiftInteropKt.refreshAccessStatesOrMessage(self.repo)
                    self.accessByPlayerId = self.repo.accessByPlayerId.value
                    return message
                } catch {
                    return PlayerInviteCopy.shared.errorMessage(kind: .network)
                }
            },
            createInvite: {
                do {
                    let outcome = try await SwiftInteropKt.createInviteForSwift(self.repo, playerId: playerId)
                    self.accessByPlayerId = self.repo.accessByPlayerId.value
                    if let message = outcome.errorMessage {
                        self.errorMessage = message
                        return nil
                    }
                    return outcome.invite
                } catch {
                    self.errorMessage = PlayerInviteCopy.shared.errorMessage(kind: .unknown)
                    return nil
                }
            },
            onError: { message in
                self.errorMessage = message
            }
        )
    }

    @discardableResult
    func createInvite(playerId: String) async -> CreatedInvite? {
        busyPlayerId = playerId
        defer { if busyPlayerId == playerId { busyPlayerId = nil } }
        do {
            let outcome = try await SwiftInteropKt.createInviteForSwift(repo, playerId: playerId)
            accessByPlayerId = repo.accessByPlayerId.value
            if let message = outcome.errorMessage {
                errorMessage = message
                return nil
            }
            return outcome.invite
        } catch {
            errorMessage = PlayerInviteCopy.shared.errorMessage(kind: .unknown)
            return nil
        }
    }

    @discardableResult
    func revokeInvite(playerId: String) async -> Bool {
        busyPlayerId = playerId
        defer { if busyPlayerId == playerId { busyPlayerId = nil } }
        do {
            if let message = try await SwiftInteropKt.revokeInviteOrMessage(repo, playerId: playerId) {
                errorMessage = message
                return false
            }
            return true
        } catch {
            errorMessage = PlayerInviteCopy.shared.errorMessage(kind: .unknown)
            return false
        }
    }

    @discardableResult
    func unlinkPlayer(playerId: String) async -> Bool {
        busyPlayerId = playerId
        defer { if busyPlayerId == playerId { busyPlayerId = nil } }
        do {
            if let message = try await SwiftInteropKt.unlinkPlayerOrMessage(repo, playerId: playerId) {
                errorMessage = message
                return false
            }
            return true
        } catch {
            errorMessage = PlayerInviteCopy.shared.errorMessage(kind: .unknown)
            return false
        }
    }

    func redeemExistingCode(_ code: String) async -> RedeemInviteOutcome {
        do {
            return try await SwiftInteropKt.redeemInviteExistingAccountForSwift(repo, code: code)
        } catch {
            return RedeemInviteOutcome(
                redeemed: nil,
                errorKind: .unknown,
                errorMessage: PlayerInviteCopy.shared.errorMessage(kind: .unknown)
            )
        }
    }

    func errorShown() {
        errorMessage = nil
    }
}
