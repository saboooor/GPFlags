package me.ryanhamshire.GPFlags;

import me.ryanhamshire.GPFlags.FlagManager.ClaimEdit;
import me.ryanhamshire.GPFlags.flags.FlagDef_ChangeBiome;
import me.ryanhamshire.GPFlags.flags.FlagDefinition;
import me.ryanhamshire.GPFlags.util.AtomicFiles;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlagManagerTest {
    @TempDir Path folder;
    MockedStatic<Bukkit> bukkit;
    FlagManager manager;
    final Claim claim = mock(Claim.class);
    final FlagDefinition def = mock(FlagDefinition.class);
    final String initial = "'42':\n  changebiome:\n    params: plains\n    value: true\n";

    @BeforeEach void setup() throws Exception {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getWorlds).thenReturn(List.of());
        FlagsDataStore.PRIOR_CONFIG_VERSION = 1;
        when(claim.getID()).thenReturn(42L);
        when(def.getName()).thenReturn("ChangeBiome");
        when(def.validateParameters(anyString(), any())).thenAnswer(call ->
                new SetFlagResult(!"invalid".equals(call.getArgument(0)), Messages.ChangeBiomeSet));
        manager = new FlagManager();
        manager.registerFlagDefinition(def);
        assertTrue(manager.load(initial).isEmpty());
    }

    @AfterEach void reset() {
        FlagsDataStore.PRIOR_CONFIG_VERSION = 0;
        bukkit.close();
    }

    @Test void rawLookupUsesCanonicalKeysEvenForResizeEvents() {
        assertSame(manager.getRawClaimFlag(claim, "changebiome"), manager.getRawClaimFlag(claim, "ChangeBiome"));
    }

    @Test void malformedReloadPreservesTheLiveMapAndTheOnDiskCopy() throws Exception {
        var file = folder.resolve("flags.yml");
        String invalid = "'42': [\n";
        Files.writeString(file, invalid);
        assertThrows(InvalidConfigurationException.class, () -> manager.load(file.toFile()));
        assertNotNull(manager.getRawClaimFlag(claim, "changebiome"));
        assertThrows(IOException.class, () -> manager.save(file.toString()));
        assertEquals(invalid, Files.readString(file));
    }

    @Test void invalidFlagDoesNotActivateOtherEntriesOrDropTheLastWorkingSet() throws Exception {
        clearInvocations(def);
        var errors = manager.load("'51':\n  ChangeBiome: desert\n'52':\n  ChangeBiome: invalid\n");
        assertEquals(1, errors.size());
        assertNotNull(manager.getRawClaimFlag(claim, "changebiome"));
        assertTrue(manager.getFlags("51").isEmpty());
        verify(def, never()).incrementInstances();
        assertFalse(manager.setFlag("42", def, true, null, "forest").isSuccess());
        assertFalse(manager.unSetFlag("42", def).isSuccess());
        assertTrue(manager.load(initial.replace("plains", "forest")).isEmpty());
        assertEquals("forest", manager.getRawClaimFlag(claim, "changebiome").getParameters());
        assertTrue(manager.setFlag("42", def, true, null, "plains").isSuccess());
    }

    @Test void malformedSectionsAndBooleanFieldsCannotBecomeImplicitTrue() {
        for (String text : List.of("'42': oops", "'42':\n  changebiome:\n    value: never",
                "'42':\n  changebiome:\n    params: [desert]")) {
            assertThrows(InvalidConfigurationException.class, () -> manager.load(text), text);
            assertNotNull(manager.getRawClaimFlag(claim, "changebiome"));
        }
    }

    @Test void temporarilyUnavailableDefinitionsSurviveASaveAndReload() throws Exception {
        var file = folder.resolve("flags.yml");
        manager.load(initial + "  optional:\n    params: 'preserve me'\n    value: false\n");
        manager.save(file.toString());
        var data = YamlConfiguration.loadConfiguration(file.toFile());
        assertEquals("preserve me", data.getString("42.optional.params"));
        assertFalse(data.getBoolean("42.optional.value", true));
        assertTrue(manager.load(file.toFile()).isEmpty());
        assertEquals("plains", manager.getRawClaimFlag(claim, "changebiome").getParameters());
    }

    @Test void transfersClearTheRightClaimAndRunCleanupOnlyOnce() throws Exception {
        manager.load(initial + "  optional: plugin-data\n'421':\n  changebiome: desert\n  optional: other\n");
        var target = folder.resolve("flags.yml");
        manager.clearTransferredClaim(claim, target.toFile());
        manager.clearTransferredClaim(claim, target.toFile());
        assertTrue(manager.getFlags("42").isEmpty());
        assertEquals(1, manager.getFlags("421").size());
        verify(def).onFlagUnset(claim);
        var data = YamlConfiguration.loadConfiguration(target.toFile());
        assertFalse(data.contains("42"));
        assertEquals("desert", data.getString("421.changebiome.params"));
        assertEquals("other", data.getString("421.optional"));
    }

    @Test void failedTransferSaveKeepsAllFlagsAndDoesNotRunWorldCleanup() throws Exception {
        manager.load(initial + "  optional: plugin-data\n");
        var original = manager.flagsToString();
        var target = Files.createDirectory(folder.resolve("flags.yml"));
        assertThrows(IOException.class, () -> manager.clearTransferredClaim(claim, target.toFile()));
        assertEquals(original, manager.flagsToString());
        verify(def, never()).onFlagUnset(any());
        try (var files = Files.list(folder)) {
            assertEquals(List.of(target), files.toList());
        }
    }

    @Test void bothTransferSettingNamesAndUnloadedWorldSettingsSurviveRoundTrips() throws Exception {
        var config = new YamlConfiguration();
        config.set("World Flags.Legacy.Reset Flags On Transfer Claim", true);
        config.set("World Flags.Modern.Clear Flags On Transfer Claim", true);
        config.set("World Flags.Offline.Message", "keep this");
        config.set("World Flags.Both.Reset Flags On Transfer Claim", true);
        config.set("World Flags.Both.Clear Flags On Transfer Claim", false);
        var worlds = List.of("Legacy", "Modern", "Default", "Both");
        for (int index = 0; index < 2; index++) {
            var settings = new WorldSettingsManager();
            GPFlagsConfig.applyWorldSettings(config, settings, worlds);
            assertTrue(settings.get("Legacy").clearFlagsOnTransferClaim);
            assertTrue(settings.get("Modern").clearFlagsOnTransferClaim);
            assertFalse(settings.get("Default").clearFlagsOnTransferClaim);
            assertFalse(settings.get("Both").clearFlagsOnTransferClaim);
            config.loadFromString(config.saveToString());
            assertEquals("keep this", config.getString("World Flags.Offline.Message"));
        }
    }

    @Test void malformedUtf8AndDirectoriesAreReadErrorsNotEmptyConfigurations() throws Exception {
        var bad = folder.resolve("flags.yml");
        Files.write(bad, new byte[]{(byte)0xc3, (byte)0x28});
        assertThrows(IOException.class, () -> manager.load(bad.toFile()));
        assertFalse(manager.canEditFlags());
        assertThrows(IOException.class, () -> manager.load(folder.toFile()));
        assertNotNull(manager.getRawClaimFlag(claim, "ChangeBiome"));
    }

    @Test void callbacksCanOnlySeeAlreadySavedEditsAndExplicitOffSurvivesReload() throws Exception {
        var output = folder.resolve("flags.yml").toFile();
        when(def.getUnSetMessage()).thenReturn(new MessageSpecifier(Messages.ChangeBiomeUnset));
        doAnswer(invocation -> {
            var saved = YamlConfiguration.loadConfiguration(output);
            assertEquals(invocation.getArgument(1, String.class), saved.getString("42.changebiome.params"));
            assertEquals(Files.readString(output.toPath()), manager.flagsToString());
            return null;
        }).when(def).onFlagSet(any(), anyString());
        doAnswer(invocation -> {
            assertEquals(Files.readString(output.toPath()), manager.flagsToString());
            return null;
        }).when(def).onFlagUnset(any());

        assertTrue(manager.editClaimFlag(output, claim, def, ClaimEdit.SET, null, "snowy", "slopes").isSuccess());
        verify(def).onFlagSet(claim, "snowy slopes");
        assertTrue(manager.editClaimFlag(output, claim, def, ClaimEdit.DISABLE, null).isSuccess());
        assertFalse(manager.getRawClaimFlag(claim, "ChangeBiome").getSet());
        assertTrue(manager.load(output).isEmpty());
        assertFalse(manager.getRawClaimFlag(claim, "ChangeBiome").getSet());
        assertTrue(manager.editClaimFlag(output, claim, def, ClaimEdit.UNSET, null).isSuccess());
        assertNull(manager.getRawClaimFlag(claim, "ChangeBiome"));
        assertTrue(manager.editClaimFlag(output, claim, def, ClaimEdit.UNSET, null).isSuccess());
        assertFalse(manager.getRawClaimFlag(claim, "ChangeBiome").getSet(), "local off masks an inherited flag");
        verify(def, times(3)).onFlagUnset(claim);
        assertTrue(manager.editClaimFlag(output, claim, def, ClaimEdit.SET, null, "forest").isSuccess());
        verify(def).onFlagSet(claim, "forest");
        verify(def, times(2)).incrementInstances();
    }

    @Test void invalidClaimsAndFailedWritesCannotTriggerHooksOrConfuseMemory() throws Exception {
        var destination = Files.createDirectory(folder.resolve("flags.yml"));
        String before = manager.flagsToString();
        bukkit.when(Bukkit::getLogger).thenReturn(mock(java.util.logging.Logger.class));
        for (var edit : ClaimEdit.values()) {
            var result = manager.editClaimFlag(destination.toFile(), claim, def, edit, null, "desert");
            assertFalse(result.isSuccess());
            assertEquals(Messages.FlagSaveFailed, result.getMessage().getMessageID());
            assertEquals(before, manager.flagsToString());
        }
        for (Long id : new Long[]{null, -1L, -2L}) {
            when(claim.getID()).thenReturn(id);
            assertNull(manager.getRawClaimFlag(claim, "ChangeBiome"));
            var result = manager.editClaimFlag(destination.toFile(), claim, def, ClaimEdit.SET, null, "desert");
            assertFalse(result.isSuccess());
            assertEquals(Messages.UpdateGPForSubdivisionFlags, result.getMessage().getMessageID());
        }
        verify(def, never()).onFlagSet(any(), anyString());
        verify(def, never()).onFlagUnset(any());
        assertEquals(before, manager.flagsToString());
    }

    @Test void brokenFlagsOrFailedWritesNeverQueueABiomeEdit() throws Exception {
        var biome = mock(FlagDef_ChangeBiome.class);
        when(biome.getName()).thenReturn("ChangeBiome");
        when(biome.validateParameters(anyString(), any())).thenReturn(new SetFlagResult(true, Messages.ChangeBiomeSet));
        bukkit.when(Bukkit::getLogger).thenReturn(mock(java.util.logging.Logger.class));
        var destination = Files.createDirectory(folder.resolve("flags.yml"));
        assertFalse(manager.editClaimFlag(destination.toFile(), claim, biome, ClaimEdit.SET, null, "desert").isSuccess());
        Files.delete(destination);
        Files.writeString(destination, "broken: [");
        assertThrows(InvalidConfigurationException.class, () -> manager.load(destination.toFile()));
        assertFalse(manager.editClaimFlag(destination.toFile(), claim, biome, ClaimEdit.SET, null, "desert").isSuccess());
        verify(biome, never()).request(any(), any(), any());
        assertEquals("broken: [", Files.readString(destination));
    }

    @Test void refusedBiomeJobRollsBackTheSavedAndInMemoryFlag() throws Exception {
        var biome = mock(FlagDef_ChangeBiome.class);
        when(biome.getName()).thenReturn("ChangeBiome");
        when(biome.validateParameters(anyString(), any())).thenReturn(new SetFlagResult(true, Messages.ChangeBiomeSet));
        var destination = folder.resolve("flags.yml");
        manager.save(destination.toString());
        var before = Files.readString(destination);
        when(biome.request(eq(claim), isNull(), any())).thenAnswer(invocation -> {
            assertEquals(manager.flagsToString(), Files.readString(destination));
            return new SetFlagResult(false, Messages.ChangeBiomeFailed);
        });
        for (var edit : ClaimEdit.values()) {
            assertFalse(manager.editClaimFlag(destination.toFile(), claim, biome, edit, null, "desert").isSuccess());
            assertEquals("plains", manager.getRawClaimFlag(claim, "ChangeBiome").getParameters());
            assertEquals(before, Files.readString(destination));
        }
        verify(biome, times(3)).request(eq(claim), isNull(), any());
    }

    @Test void atomicFileReaderKeepsFinalNewlinesInMultilineSettings() throws Exception {
        var file = folder.resolve("config.yml");
        String content = "name: |+\n  line 1\n  line 2\n\n";
        Files.writeString(file, content);
        assertEquals(content, AtomicFiles.read(file));
        assertEquals("line 1\nline 2\n\n", AtomicFiles.yaml(file).getString("name"));
    }

    @Test void missingOrTruncatedReloadCannotAccidentallyClearEverything() throws Exception {
        var file = folder.resolve("flags.yml");
        assertTrue(new FlagManager().load(file.toFile()).isEmpty(), "allow a brand new server");
        for (String input : new String[]{null, "", "# copy in progress\n", "   \n"}) {
            if (input != null) Files.writeString(file, input);
            assertThrows(InvalidConfigurationException.class, () -> manager.load(file.toFile()));
            assertFalse(manager.canEditFlags());
            assertNotNull(manager.getRawClaimFlag(claim, "ChangeBiome"));
        }
        Files.writeString(file, "{}\n");
        assertTrue(manager.load(file.toFile()).isEmpty());
        assertTrue(manager.canEditFlags());
        assertNull(manager.getRawClaimFlag(claim, "ChangeBiome"));
    }

    @Test void conflictingNamesAndMistypedFieldsCannotSilentlyChangeFlagState() throws Exception {
        for (String input : List.of(initial + "  ChangeBiome: desert\n",
                "'42':\n  ChangeBiome:\n    enabled: false\n", "'42':\n  ChangeBiome: {}\n")) {
            assertThrows(InvalidConfigurationException.class, () -> manager.load(input));
            assertEquals("plains", manager.getRawClaimFlag(claim, "ChangeBiome").getParameters());
        }
    }
}
