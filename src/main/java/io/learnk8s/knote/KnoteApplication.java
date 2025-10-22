package io.learnk8s.knote;

import io.minio.MinioClient;
import io.minio.errors.MinioException;
import lombok.*;
import org.apache.commons.io.IOUtils;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import jakarta.annotation.PostConstruct;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@SpringBootApplication
public class KnoteApplication {
    public static void main(String[] args) {
        SpringApplication.run(KnoteApplication.class, args);
    }
}

/* ==============================
   === ENTIDADES Y REPOSITORIO ===
   ============================== */
interface NotesRepository extends MongoRepository<Note, String> {}

@Document(collection = "notes")
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
class Note {
    @Id
    private String id;
    private String description;

    @Override
    public String toString() {
        return description;
    }
}

/* ==============================
   === PROPIEDADES DE LA APP ===
   ============================== */
@ConfigurationProperties(prefix = "knote")
class KnoteProperties {

    @Value("${minio.host:minio}")
    private String minioHost;

    @Value("${minio.bucket:image-storage}")
    private String minioBucket;

    @Value("${minio.access.key:mykey}")
    private String minioAccessKey;

    @Value("${minio.secret.key:mysecret}")
    private String minioSecretKey;

    public String getMinioHost() { return minioHost; }
    public String getMinioBucket() { return minioBucket; }
    public String getMinioAccessKey() { return minioAccessKey; }
    public String getMinioSecretKey() { return minioSecretKey; }
}

/* ==============================
   === CONTROLADOR PRINCIPAL ===
   ============================== */
@Controller
@EnableConfigurationProperties(KnoteProperties.class)
class KNoteController {

    @Autowired
    private NotesRepository notesRepository;

    @Autowired
    private KnoteProperties properties;

    private final Parser parser = Parser.builder().build();
    private final HtmlRenderer renderer = HtmlRenderer.builder().build();
    private MinioClient minioClient;

    /* --------------------------
       Inicializar conexión MinIO
       -------------------------- */
    @PostConstruct
    public void init() throws InterruptedException {
        boolean success = false;
        while (!success) {
            try {
                minioClient = MinioClient.builder()
                        .endpoint("http://" + properties.getMinioHost() + ":9000")
                        .credentials(properties.getMinioAccessKey(), properties.getMinioSecretKey())
                        .build();

                boolean exists = minioClient.bucketExists(b -> b.bucket(properties.getMinioBucket()));
                if (!exists) {
                    minioClient.makeBucket(b -> b.bucket(properties.getMinioBucket()));
                    System.out.println("> Bucket creado: " + properties.getMinioBucket());
                } else {
                    System.out.println("> Bucket ya existe.");
                }
                success = true;
            } catch (Exception e) {
                System.out.println("> Esperando conexión con MinIO...");
                Thread.sleep(5000);
            }
        }
        System.out.println("> Conexión establecida con MinIO.");
    }

    /* --------------------------
       Página principal
       -------------------------- */
    @GetMapping("/")
    public String index(Model model) {
        getAllNotes(model);
        return "index";
    }

    /* --------------------------
       Guardar nota o subir imagen
       -------------------------- */
    @PostMapping("/note")
    public String saveNotes(@RequestParam("image") MultipartFile file,
                            @RequestParam String description,
                            @RequestParam(required = false) String publish,
                            @RequestParam(required = false) String upload,
                            Model model) throws Exception {

        if ("Publish".equals(publish)) {
            saveNote(description, model);
            getAllNotes(model);
            return "redirect:/";
        }

        if ("Upload".equals(upload) && file != null && !file.isEmpty()) {
            uploadImage(file, description, model);
            getAllNotes(model);
            return "index";
        }

        return "index";
    }

    /* --------------------------
       Listar todas las notas
       -------------------------- */
    private void getAllNotes(Model model) {
        List<Note> notes = notesRepository.findAll();
        Collections.reverse(notes);
        model.addAttribute("notes", notes);
    }

    /* --------------------------
       Guardar nota con Markdown
       -------------------------- */
    private void saveNote(String description, Model model) {
        if (description != null && !description.trim().isEmpty()) {
            Node document = parser.parse(description.trim());
            String html = renderer.render(document);
            notesRepository.save(new Note(null, html));
            model.addAttribute("description", "");
        }
    }

    /* --------------------------
       Subir imagen a MinIO
       -------------------------- */
    private void uploadImage(MultipartFile file, String description, Model model) throws Exception {
        String fileId = UUID.randomUUID().toString() + "." +
                file.getOriginalFilename().split("\\.")[1];

        try (InputStream inputStream = file.getInputStream()) {
            minioClient.putObject(
                    p -> p.bucket(properties.getMinioBucket())
                            .object(fileId)
                            .stream(inputStream, file.getSize(), -1)
                            .contentType(file.getContentType())
            );
        }

        model.addAttribute("description",
                description + " ![](/img/" + fileId + ")");
    }

    /* --------------------------
       Servir imágenes desde MinIO
       -------------------------- */
    @GetMapping(value = "/img/{name}", produces = MediaType.IMAGE_PNG_VALUE)
    @ResponseBody
    public byte[] getImageByName(@PathVariable String name) throws Exception {
        try (InputStream stream = minioClient.getObject(p ->
                p.bucket(properties.getMinioBucket()).object(name))) {
            return IOUtils.toByteArray(stream);
        } catch (MinioException e) {
            e.printStackTrace();
            return new byte[0];
        }
    }
}
