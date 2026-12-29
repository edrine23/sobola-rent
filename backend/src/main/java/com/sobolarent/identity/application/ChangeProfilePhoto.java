package com.sobolarent.identity.application;

import com.sobolarent.files.FileLinks;
import com.sobolarent.files.FilePurpose;
import com.sobolarent.files.FilesApi;
import com.sobolarent.identity.domain.User;
import com.sobolarent.identity.domain.UserRepository;
import com.sobolarent.platform.error.ApiException;
import com.sobolarent.platform.error.CommonErrorCode;
import com.sobolarent.platform.security.CurrentUser;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sets the signed-in user's profile photo from an upload with purpose PROFILE_PHOTO. The previous
 * photo, if any, is released (deleted) in the same transaction.
 */
@Component
public class ChangeProfilePhoto {

    static final String RECORD_TYPE = "USER_PHOTO";

    private final UserRepository users;
    private final FilesApi files;
    private final CurrentUser currentUser;

    ChangeProfilePhoto(UserRepository users, FilesApi files, CurrentUser currentUser) {
        this.users = users;
        this.files = files;
        this.currentUser = currentUser;
    }

    @Transactional
    public FileLinks handle(UUID fileId) {
        UUID me = currentUser.require().id();
        User user = users.findById(me)
                .orElseThrow(() -> new ApiException.NotFound(CommonErrorCode.NOT_FOUND, "Account not found."));
        files.attach(fileId, me, FilePurpose.PROFILE_PHOTO, RECORD_TYPE, me);
        UUID previous = user.changePhoto(fileId);
        if (previous != null && !previous.equals(fileId)) {
            files.release(previous);
        }
        return files.linksForCurrentUser(fileId).orElseThrow();
    }
}
