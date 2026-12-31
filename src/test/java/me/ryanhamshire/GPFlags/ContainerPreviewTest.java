package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.flags.FlagDef_ViewContainers;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.DataStore;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContainerPreviewTest {
    final GPFlags plugin = mock(GPFlags.class);
    final FlagManager manager = mock(FlagManager.class);
    final FlagDef_ViewContainers views = spy(new FlagDef_ViewContainers(manager, plugin));
    final Player player = mock(Player.class);
    final DoubleChestInventory original = mock(DoubleChestInventory.class);
    final Inventory copy = mock(Inventory.class);
    final PlayerInteractEvent click = mock(PlayerInteractEvent.class);
    final Claim claim = mock(Claim.class);
    final ItemStack item = mock(ItemStack.class);
    final ItemStack snapshot = mock(ItemStack.class);
    MockedStatic<Bukkit> bukkit;
    GriefPrevention previous;

    @BeforeEach void setup() {
        previous = GriefPrevention.instance;
        GriefPrevention.instance = mock(GriefPrevention.class);
        DataStore store = mock(DataStore.class);
        GriefPrevention.instance.dataStore = store;
        var block = mock(Block.class);
        var chest = mock(Chest.class);
        var location = new Location(mock(World.class), 1, 64, 1);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(click.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(click.getClickedBlock()).thenReturn(block);
        when(click.getPlayer()).thenReturn(player);
        when(block.getState()).thenReturn(chest);
        when(block.getLocation()).thenReturn(location);
        when(chest.getInventory()).thenReturn(original);
        when(item.clone()).thenReturn(snapshot);
        when(original.getContents()).thenReturn(new ItemStack[]{item, null});
        when(store.getPlayerData(id)).thenReturn(mock(PlayerData.class));
        when(store.getClaimAt(eq(location), eq(false), any())).thenReturn(claim);
        when(claim.checkPermission(player, ClaimPermission.Inventory, null)).thenReturn(() -> "Denied");
        doReturn(new Flag(views, "")).when(views).getFlagInstanceAtLocation(location, null);
        bukkit = mockStatic(Bukkit.class);
        when(player.openInventory(any(Inventory.class))).thenReturn(mock(InventoryView.class));
        preview(copy);
    }

    void preview(Inventory inventory) {
        bukkit.when(() -> Bukkit.createInventory(null, 54)).thenReturn(inventory);
        when(inventory.getSize()).thenReturn(54);
        when(inventory.getViewers()).thenReturn(List.of(player));
    }

    void close(Inventory inventory) {
        var event = mock(InventoryCloseEvent.class);
        when(event.getInventory()).thenReturn(inventory);
        when(event.getPlayer()).thenReturn(player);
        views.onInvClose(event);
    }

    @AfterEach void reset() {
        FlagDef_ViewContainers.closePreviews();
        if (bukkit != null) bukkit.close();
        GriefPrevention.instance = previous;
    }

    @Test void untrustedPlayersReceiveOnlyAnIndependentCopy() {
        views.onInvOpen(click);
        verify(player).openInventory(copy);
        verify(click).setCancelled(true);
        verify(copy).setContents(new ItemStack[]{snapshot, null});
        verify(original, never()).setContents(any());
    }

    @Test void inventoryTrustUsesTheNormalOpenFlow() {
        when(claim.checkPermission(player, ClaimPermission.Inventory, null)).thenReturn(null);
        views.onInvOpen(click);
        verify(player, never()).openInventory(any(Inventory.class));
        verify(click, never()).setCancelled(true);
    }

    @Test void draggingIntoAPreviewCannotConsumeItems() {
        views.onInvOpen(click);
        var drag = mock(InventoryDragEvent.class);
        when(drag.getInventory()).thenReturn(copy);
        when(drag.getRawSlots()).thenReturn(Set.of(0, 58));
        views.onInvDrag(drag);
        verify(drag).setCancelled(true);
    }

    @Test void draggingWithinThePlayersOwnInventoryIsUnaffected() {
        views.onInvOpen(click);
        var drag = mock(InventoryDragEvent.class);
        when(drag.getInventory()).thenReturn(copy);
        when(drag.getRawSlots()).thenReturn(Set.of(54, 55));
        views.onInvDrag(drag);
        verify(drag, never()).setCancelled(true);
    }

    @Test void canceledOpenDoesNotLeaveAPreviewTracked() {
        when(player.openInventory(copy)).thenReturn(null);
        views.onInvOpen(click);
        assertTrue(FlagDef_ViewContainers.getViewingInventories().isEmpty());
    }

    @Test void failedOpenAlsoDropsItsProvisionalGuard() {
        when(player.openInventory(copy)).thenThrow(new IllegalStateException("Open failed"));
        assertThrows(IllegalStateException.class, () -> views.onInvOpen(click));
        assertTrue(FlagDef_ViewContainers.getViewingInventories().isEmpty());
    }

    @Test void normalCloseReleasesTheGuardAndLeavesOrdinaryInventoriesAlone() {
        views.onInvOpen(click);
        var event = mock(InventoryClickEvent.class);
        when(event.getInventory()).thenReturn(original);
        views.onInvClick(event);
        verify(event, never()).setCancelled(true);
        close(copy);
        assertTrue(FlagDef_ViewContainers.getViewingInventories().isEmpty());
        verify(original, never()).clear();
    }

    @Test void aRemainingViewerKeepsTheReadOnlyGuard() {
        views.onInvOpen(click);
        var other = mock(Player.class);
        when(copy.getViewers()).thenReturn(List.of(player, other));
        close(copy);
        var event = mock(InventoryClickEvent.class);
        when(event.getInventory()).thenReturn(copy);
        views.onInvClick(event);
        verify(event).setCancelled(true);
        when(copy.getViewers()).thenReturn(List.of());
    }

    @Test void shutdownCanCloseSeveralPreviewsEvenWhenCloseEventsRunImmediately() {
        var next = mock(Inventory.class);
        views.onInvOpen(click);
        preview(next);
        views.onInvOpen(click);
        assertEquals(2, FlagDef_ViewContainers.getViewingInventories().size());
        doAnswer(call -> { close(copy); close(next); return null; }).when(player).closeInventory();
        FlagDef_ViewContainers.closePreviews();
        assertTrue(FlagDef_ViewContainers.getViewingInventories().isEmpty());
        verify(copy).clear();
        verify(next).clear();
        verify(original, never()).clear();
        verify(original, never()).setContents(any());
    }
}
