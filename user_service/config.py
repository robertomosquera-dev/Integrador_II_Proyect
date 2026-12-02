import os


def device_change_expose_code() -> bool:
    enabled = os.getenv('DEVICE_CHANGE_EXPOSE_CODE', 'false').lower() == 'true'
    if enabled and os.getenv('APP_ENV', '').lower() != 'development':
        raise ValueError('La exposición del código solo está permitida en desarrollo')
    return enabled
