package com.smartkey.device.service;

import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.CommandStatus;
import com.smartkey.device.domain.CommandType;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.OfflineCodeRepository;
import com.smartkey.device.protocol.SyncCodeEntry;

//reconciliation: the backend pushes the full live code list until the box confirms the current version
@Service
public class CodeSyncService {

    private static final Set<CommandStatus> IN_FLIGHT = EnumSet.of(CommandStatus.PENDING, CommandStatus.SENT);

    private final OfflineCodeRepository codes;
    private final DeviceCommandRepository commands;
    private final CommandService commandService;
    private final Clock clock;

    public CodeSyncService(OfflineCodeRepository codes, DeviceCommandRepository commands,
                           CommandService commandService, Clock clock) {
        this.codes = codes;
        this.commands = commands;
        this.commandService = commandService;
        this.clock = clock;
    }

    //cheap when nothing changed, it runs on every heartbeat
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<DeviceCommand> syncIfNeeded(KeyBox box) {
        if (!box.hasUnsyncedCodes()) {
            return Optional.empty();
        }
        return Optional.of(queue(box));
    }

    //a sync of the current version that is already in flight is reused, an older one is replaced
    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceCommand queue(KeyBox box) {
        long version = box.getCodesVersion();
        List<DeviceCommand> inFlight = commands.findByKeyBoxIdAndTypeAndStatusIn(box.getId(),
                CommandType.SYNC_CODES, IN_FLIGHT);
        for (DeviceCommand running : inFlight) {
            if (running.getSyncVersion() != null && running.getSyncVersion() == version) {
                return running;
            }
        }
        inFlight.forEach(DeviceCommand::expire);
        List<SyncCodeEntry> entries = codes.findActive(box.getId(), clock.instant()).stream()
                .map(code -> new SyncCodeEntry(code.getId(), code.getSlotNumber(), code.getKind(),
                        SyncCodeEntry.ALGORITHM, code.getPbkdf2Iterations(), code.getPbkdf2Salt(),
                        code.getPbkdf2Hash(), code.getValidFrom(), code.getValidUntil()))
                .toList();
        return commandService.enqueueSyncCodes(box, version, entries);
    }
}
