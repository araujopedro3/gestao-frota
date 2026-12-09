package br.com.gestaofrota.backup.ferramenta;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;

/** Restringe arquivos sensíveis (chave, pasta de trabalho) ao usuário dono do processo. */
final class Permissoes {

    private Permissoes() {
    }

    static void restringir(Path arquivo) throws IOException {
        var posix = Files.getFileAttributeView(arquivo, PosixFileAttributeView.class);
        if (posix != null) {
            posix.setPermissions(PosixFilePermissions.fromString(Files.isDirectory(arquivo) ? "rwx------" : "rw-------"));
            return;
        }
        var acl = Files.getFileAttributeView(arquivo, AclFileAttributeView.class);
        if (acl != null) {
            var dono = Files.getOwner(arquivo);
            acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(dono)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
        }
    }
}
