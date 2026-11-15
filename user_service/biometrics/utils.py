import cv2

def generar_embedding(imagen, rostro, reconocedor):
    rostro_alineado = reconocedor.alignCrop(
        imagen,
        rostro
    )
    embedding = reconocedor.feature(
        rostro_alineado
    )
    return embedding

def redimension_imagen(
        alto_ac,
        ancho_ac,
        img,
        red:int=640
) :
    escala = min(1.0, red / max(alto_ac, ancho_ac))
    if escala < 1:
        img = cv2.resize(
            img, None,
            fx=escala, fy=escala,
            interpolation=cv2.INTER_AREA,
        )
    return img