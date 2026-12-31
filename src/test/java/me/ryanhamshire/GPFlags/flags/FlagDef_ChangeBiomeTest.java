package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GPFlags.util.*;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.event.world.WorldUnloadEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlagDef_ChangeBiomeTest {
    @TempDir Path folder;
    final GPFlags plugin = mock(GPFlags.class);
    final FlagManager manager = mock(FlagManager.class);
    final World world = mock(World.class);
    final Claim claim = mock(Claim.class);
    final CommandSender user = mock(CommandSender.class);
    final BiomeQueue queue = mock(BiomeQueue.class);
    final BiomeGrid grid = mock(BiomeGrid.class);
    final UUID id = UUID.randomUUID();
    BiomeBackups backups;
    FlagDef_ChangeBiome definition;
    MockedStatic<MessagingUtil> messages;

    @BeforeEach void setup() {
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(mock(Logger.class));
        when(world.getUID()).thenReturn(id);
        when(manager.canEditFlags()).thenReturn(true);
        when(claim.getID()).thenReturn(42L);
        bounds(claim, -2, 17);
        when(grid.worldId()).thenReturn(id);
        when(grid.minHeight()).thenReturn(-64);
        when(grid.maxHeight()).thenReturn(-56);
        when(grid.registered("minecraft:snowy_slopes")).thenReturn(true);
        when(grid.registered("custom:blue")).thenReturn(true);
        when(grid.registered("minecraft:plains")).thenReturn(true);
        when(grid.read(anyInt(), anyInt(), anyInt())).thenReturn("minecraft:plains");
        backups = spy(new BiomeBackups(plugin));
        doReturn(grid).when(backups).grid(world);
        definition = new FlagDef_ChangeBiome(manager, plugin, backups, queue);
        messages = mockStatic(MessagingUtil.class);
    }

    @AfterEach void reset() {
        if (messages != null) messages.close();
    }

    void bounds(Claim target, int min, int max) {
        when(target.getLesserBoundaryCorner()).thenReturn(new Location(world, min, -120, 0));
        when(target.getGreaterBoundaryCorner()).thenReturn(new Location(world, max, 50, 3));
    }

    void saved(String value) {
        Flag flag = mock(Flag.class);
        when(flag.getSet()).thenReturn(true);
        when(flag.getParameters()).thenReturn(value);
        when(manager.getRawClaimFlag(claim, "ChangeBiome")).thenReturn(flag);
    }

    BiomeBackups.Job submitted() {
        var captor = org.mockito.ArgumentCaptor.forClass(BiomeBackups.Job.class);
        verify(queue).submit(eq(42L), captor.capture(), any(), any());
        clearInvocations(queue);
        return captor.getValue();
    }

    @Test void biomePermissionsPreserveNamespacesAndCheckRegistration() throws Exception {
        assertFalse(definition.request(claim, user, "Snowy Slopes").isSuccess());
        assertFalse(definition.request(claim, user, "CUSTOM:Blue").isSuccess());
        verify(user).hasPermission("gpflags.flag.changebiome.snowy_slopes");
        verify(user).hasPermission("gpflags.flag.changebiome.custom:blue");
        when(user.hasPermission(anyString())).thenReturn(true);
        for (String value : new String[]{"", "a:b:c", "bad!", "deleted:name"}) {
            assertFalse(definition.request(claim, user, value).isSuccess());
        }
        verifyNoInteractions(queue);
        assertTrue(backups.pending().isEmpty());
        assertTrue(definition.changeBiome(user, claim, "CUSTOM:Blue"));
        assertEquals("custom:blue", backups.pending().get(0).target);
        var job = submitted();
        assertEquals(3L, job.total());
        assertFalse(job.step());
        verify(grid, times(2)).write(eq(-4), anyInt(), eq(0), eq("custom:blue"));
        verify(grid).write(-4, -64, 0, "custom:blue");
        verify(grid).write(-4, -60, 0, "custom:blue");
    }

    @Test void noJobsDuringReadFailureOrForUnidentifiedSubdivisions() throws Exception {
        when(manager.canEditFlags()).thenReturn(false);
        assertFalse(definition.request(claim, user, "custom:blue").isSuccess());
        assertFalse(definition.request(claim, user, null).isSuccess());
        when(manager.canEditFlags()).thenReturn(true);
        when(claim.getID()).thenReturn(null);
        assertFalse(definition.request(claim, user, "custom:blue").isSuccess());
        when(claim.getID()).thenReturn(-1L);
        assertFalse(definition.request(claim, user, null).isSuccess());
        verifyNoInteractions(queue);
        assertTrue(backups.pending().isEmpty());
    }

    @Test void restartRequiresTheSameClaimWorldAndActiveTargetAndUsesCurrentBounds() throws Exception {
        when(user.hasPermission(anyString())).thenReturn(true);
        assertTrue(definition.changeBiome(user, claim, "Snowy Slopes"));
        assertFalse(submitted().step());
        var op = backups.pending().get(0);
        assertEquals("minecraft:snowy_slopes", op.target);
        assertFalse(definition.resume(op, world, null));
        assertFalse(definition.resume(op, world, claim));
        saved("custom:blue");
        assertFalse(definition.resume(op, world, claim));
        saved("minecraft:snowy_slopes");
        assertFalse(definition.resume(op, mock(World.class), claim));
        when(claim.getID()).thenReturn(41L);
        assertFalse(definition.resume(op, world, claim));
        when(claim.getID()).thenReturn(42L);
        when(manager.canEditFlags()).thenReturn(false);
        assertFalse(definition.resume(op, world, claim));
        verifyNoInteractions(queue);
        when(manager.canEditFlags()).thenReturn(true);
        bounds(claim, 0, 3);
        assertTrue(definition.resume(op, world, claim));
        var restarted = submitted();
        assertEquals(1L, restarted.total());
        assertFalse(restarted.step()); // preflight
        assertFalse(restarted.step()); // restore the released chunk
        assertTrue(restarted.step());  // new bounds
        verify(grid).write(-4, -64, 0, "minecraft:plains");
        verify(grid).write(0, -64, 0, "minecraft:snowy_slopes");
        assertTrue(backups.pending().isEmpty());
    }

    @Test void interruptedRestoreResumesAfterDeletionButNeverOverAnActiveFlag() throws Exception {
        when(user.hasPermission(anyString())).thenReturn(true);
        assertTrue(definition.changeBiome(user, claim, "custom:blue"));
        assertFalse(submitted().step());
        definition.onFlagUnset(claim);
        verify(queue).cancel(42L);
        var restore = submitted();
        assertEquals(0, restore.total());
        var op = backups.pending().get(0);
        assertNull(op.target);
        saved("custom:blue");
        assertFalse(definition.resume(op, world, claim));
        assertTrue(definition.resume(op, world, null));
        var restarted = submitted();
        assertFalse(restarted.step());
        assertTrue(restarted.step());
        assertFalse(backups.hasBackup(42));
        verify(grid).write(-4, -64, 0, "minecraft:plains");
    }

    @Test void resizeUsesOriginalIdEvenWhenTheTemporaryNewClaimHasNone() throws Exception {
        var proposed = mock(Claim.class);
        when(proposed.getID()).thenReturn(null);
        bounds(proposed, 0, 31);
        definition.resize(claim, proposed, "custom:blue");
        assertEquals(2, submitted().total());
        assertEquals(42, backups.pending().get(0).id);
        definition.onWorldUnload(new WorldUnloadEvent(world));
        verify(queue).cancelWorld(id);
        definition.stop();
        verify(queue).stop();
        assertEquals(1, backups.pending().size());
    }
}
