package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.flags.FlagDef_NoMobSpawns;
import me.ryanhamshire.GPFlags.flags.FlagDef_NoMonsterSpawns;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.mockito.Mockito.*;

class MobSpawnSettingsTest {
    @ParameterizedTest
    @EnumSource(value = SpawnReason.class, names = {"SPAWNER", "SPAWNER_EGG", "TRIAL_SPAWNER"})
    void eachFlagUsesItsOwnSpawnerSetting(SpawnReason reason) {
        var plugin = mock(GPFlags.class);
        var flags = mock(FlagManager.class);
        var world = mock(World.class);
        var settings = new WorldSettingsManager();
        var rules = settings.create("world");
        when(plugin.getWorldSettingsManager()).thenReturn(settings);
        when(world.getName()).thenReturn("world");
        var location = new Location(world, 0, 65, 0);
        var mob = mock(Monster.class);
        when(mob.getWorld()).thenReturn(world);
        var event = mock(CreatureSpawnEvent.class);
        when(event.getEntity()).thenReturn(mob);
        when(event.getEntityType()).thenReturn(EntityType.ZOMBIE);
        when(event.getSpawnReason()).thenReturn(reason);
        when(event.getLocation()).thenReturn(location);
        var mobs = spy(new FlagDef_NoMobSpawns(flags, plugin));
        var monsters = spy(new FlagDef_NoMonsterSpawns(flags, plugin));
        doReturn(new Flag(mobs, "")).when(mobs).getFlagInstanceAtLocation(location, null);
        doReturn(new Flag(monsters, "")).when(monsters).getFlagInstanceAtLocation(location, null);

        rules.noMobSpawnIgnoreSpawners = false;
        rules.noMonsterSpawnIgnoreSpawners = true;
        monsters.onEntitySpawn(event);
        verify(event, never()).setCancelled(true);
        mobs.onEntitySpawn(event);
        verify(event).setCancelled(true);

        clearInvocations(event);
        rules.noMobSpawnIgnoreSpawners = true;
        rules.noMonsterSpawnIgnoreSpawners = false;
        mobs.onEntitySpawn(event);
        verify(event, never()).setCancelled(true);
        monsters.onEntitySpawn(event);
        verify(event).setCancelled(true);
    }
}
