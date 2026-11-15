def generar_embedding(imagen, rostro, reconocedor):
    rostro_alineado = reconocedor.alignCrop(
        imagen,
        rostro
    )
    embedding = reconocedor.feature(
        rostro_alineado
    )
    return embedding