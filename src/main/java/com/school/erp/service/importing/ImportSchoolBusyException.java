package com.school.erp.service.importing;

import com.school.erp.exception.ConflictException;

final class ImportSchoolBusyException extends ConflictException {
    ImportSchoolBusyException() {
        super("Another operation is changing this school. Try again shortly.");
    }
}
