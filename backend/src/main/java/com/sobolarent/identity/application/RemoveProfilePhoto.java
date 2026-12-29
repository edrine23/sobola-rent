package com.sobolarent.identity.application;

import com.sobolarent.files.FilesApi;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.security.CurrentUser;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Removes the signed-in user's profile photo; the file is deleted. Idempotent. */
@Component
public class RemoveProfilePhoto {

    private final UserRepository users;
    private final FilesApi files;
    private final CurrentUser currentUser;

    RemoveProfilePhoto(UserRepository users, FilesApi files, CurrentUser currentUser) {
        this.users = users;
        this.files = files;
        this.currentUser = currentUser;
    }

    @Transactional
    public void handle() {
        users.findById(currentUser.require().id()).ifPresent(user -> {
            UUID previous = user.removePhoto();
            if (previous != null) {
                files.release(previous);
            }
        });
    }
}
