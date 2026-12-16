package br.com.toin.piratemaps;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Persistent title and the separate, reversible permissions of a temporary holder. */
final class MapOwnership {
    static final int CLAIM_TICKS = 5 * 60 * 20;
    UUID owner;
    final Set<UUID> editors = new HashSet<>();
    UUID claimant;
    final Set<UUID> claimantEditors = new HashSet<>();
    int custodyTicks;

    MapOwnership(UUID creator) {
        owner = creator;
    }

    boolean canEdit(UUID player) {
        return controller().equals(player) || activeEditors().contains(player);
    }

    UUID controller() {
        return claimant == null ? owner : claimant;
    }

    Set<UUID> activeEditors() {
        return claimant == null ? editors : claimantEditors;
    }

    boolean changeEditor(UUID actor, UUID editor, boolean allowed) {
        if (!controller().equals(actor) || actor.equals(editor)) return false;
        return allowed ? activeEditors().add(editor) : activeEditors().remove(editor);
    }

    boolean pickUp(UUID holder) {
        boolean hadClaim = claimant != null;
        clearCustody();
        if (holder.equals(owner)) return hadClaim;
        claimant = holder;
        claimantEditors.addAll(editors);
        return true;
    }

    boolean tickPossession(UUID holder) {
        if (!holder.equals(claimant)) return false;
        if (++custodyTicks > CLAIM_TICKS) assignTitle(holder, claimantEditors);
        return true;
    }

    boolean leaveInventory(UUID holder) {
        if (!holder.equals(claimant)) return false;
        clearCustody();
        return true;
    }

    boolean transfer(UUID signatory, UUID recipient) {
        if (!owner.equals(signatory) || owner.equals(recipient)) return false;
        assignTitle(recipient, activeEditors());
        return true;
    }

    private void assignTitle(UUID recipient, Set<UUID> nextEditors) {
        var retained = Set.copyOf(nextEditors);
        owner = recipient;
        editors.clear();
        editors.addAll(retained);
        clearCustody();
    }

    private void clearCustody() {
        claimant = null;
        claimantEditors.clear();
        custodyTicks = 0;
    }
}
