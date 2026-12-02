from .models import UserStatus

ALLOWED_TRANSITIONS = {
    UserStatus.ACTIVE: {
        UserStatus.INACTIVE,
        UserStatus.SUSPENDED,
        UserStatus.BLOCKED,
    },
    UserStatus.INACTIVE: {
        UserStatus.ACTIVE,
        UserStatus.BLOCKED,
    },
    UserStatus.SUSPENDED: {
        UserStatus.ACTIVE,
        UserStatus.BLOCKED,
    },
    UserStatus.BLOCKED: set(),
}

def validate_status_transition(
        original_status: UserStatus,
        new_status: UserStatus
) -> None:
    if new_status not in ALLOWED_TRANSITIONS[original_status]:
        raise ValueError(
            f"No se permite cambiar de {original_status.value} a {new_status.value}"
        )