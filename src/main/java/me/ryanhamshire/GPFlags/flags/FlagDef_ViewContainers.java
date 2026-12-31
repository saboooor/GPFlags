package me.ryanhamshire.GPFlags.flags;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import me.ryanhamshire.GPFlags.util.Util;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;

public class FlagDef_ViewContainers extends FlagDefinition {

    private final static Set<Inventory> viewing = Collections.newSetFromMap(new WeakHashMap<Inventory, Boolean>());

    public FlagDef_ViewContainers(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @EventHandler
    public void onInvOpen(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Block block = event.getClickedBlock();
        if (block == null) return;

        BlockState state = block.getState();
        if (!(state instanceof BlockInventoryHolder)) return;

        Flag flag = this.getFlagInstanceAtLocation(block.getLocation(), null);
        if (flag == null) return;

        Player player = event.getPlayer();
        PlayerData playerData = GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());

        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(block.getLocation(), false, playerData.lastClaim);
        if (claim == null) return;

        if (Util.canInventory(claim, player)) {
            return;
        }

        Inventory original = ((BlockInventoryHolder) state).getInventory();
        Inventory copy;

        if (original instanceof DoubleChestInventory) {
            copy = Bukkit.createInventory(original.getHolder(), 54);
        } else {
            InventoryType type = original.getType();
            if (!type.isCreatable()) return;
            if (type == InventoryType.BREWING) return;
            copy = Bukkit.createInventory(original.getHolder(), type);
        }

        // The preview must be the only inventory opened by this interaction.
        event.setCancelled(true);
        ItemStack[] snapshot = original.getContents().clone();
        for (int index = 0; index < snapshot.length; index++) {
            if (snapshot[index] != null) snapshot[index] = snapshot[index].clone();
        }
        copy.setContents(snapshot);
        viewing.add(copy);
        boolean opened = false;
        try {
            opened = player.openInventory(copy) != null;
        } finally {
            if (!opened) viewing.remove(copy);
        }
    }

    @EventHandler
    public void onInvClick(InventoryClickEvent event) {
        if (event.isCancelled()) return;
        if (viewing.contains(event.getInventory())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInvDrag(InventoryDragEvent event) {
        Inventory inventory = event.getInventory();
        if (!viewing.contains(inventory)) return;
        for (int slot : event.getRawSlots()) {
            if (slot < inventory.getSize()) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onInvClose(InventoryCloseEvent event) {
        Inventory inventory = event.getInventory();
        if (!viewing.contains(inventory)) return;
        for (HumanEntity viewer : inventory.getViewers()) {
            if (!viewer.equals(event.getPlayer())) return;
        }
        viewing.remove(inventory);
    }

    public static void closePreviews() {
        // Closing a window can immediately fire a close event and remove its entry.
        for (Inventory inventory : new ArrayList<>(viewing)) {
            inventory.clear();
            for (HumanEntity viewer : new ArrayList<>(inventory.getViewers())) {
                viewer.closeInventory();
            }
            viewing.remove(inventory);
        }
    }

    @Override
    public String getName() {
        return "ViewContainers";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnableViewContainers);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisableViewContainers);
    }

    @Override
    public List<FlagType> getFlagType() {
        return Arrays.asList(FlagType.CLAIM, FlagType.DEFAULT);
    }

    public static Set<Inventory> getViewingInventories() {
        return Collections.unmodifiableSet(viewing);
    }
}
