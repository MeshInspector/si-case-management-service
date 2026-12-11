import { S3Client, GetObjectCommand } from "@aws-sdk/client-s3";
import { DynamoDBClient, GetItemCommand } from "@aws-sdk/client-dynamodb";
import { Upload } from "@aws-sdk/lib-storage";
import { getSignedUrl } from "@aws-sdk/s3-request-presigner";
import archiver from "archiver";
import { PassThrough, Readable } from "node:stream";

const ZIP_LEVEL = 0; // 0=store (max fast)
const DEFAULT_PRESIGNED_URL_EXPIRES_SEC = 900;
const REGION_SETTINGS_TABLE = process.env.REGION_SETTINGS_TABLE || "region-settings";

const ddb = new DynamoDBClient({});

export const handler = async (event) => {
    try {
        const input = typeof event === "string" ? JSON.parse(event) : (event || {});
        const { keys, outputKey, region } = input;

        if (!Array.isArray(keys) || keys.length === 0 || !outputKey) {
            throw new Error("Required fields: { keys: string[], outputKey: string }");
        }

        const { s3, bucket } = await resolveStorage(region);

        console.log(`AWS Lambda zip-files call with params ${keys} and ${outputKey}`);
        const urlExpiresSec = DEFAULT_PRESIGNED_URL_EXPIRES_SEC; // 15 min since aws lambda is limited by 15 min

        // Archive -> PassThrough -> S3 multipart upload
        const zipStream = new PassThrough();

        const uploader = new Upload({
            client: s3,
            params: {
                Bucket: bucket,
                Key: outputKey,
                Body: zipStream,
                ContentType: "application/zip"
            },
            queueSize: 4, // parallel multipart
            partSize: 8 * 1024 * 1024 // 8 MiB
        });

        const archive = archiver("zip", {
            zlib: { level: ZIP_LEVEL }
        });

        // Upload zip to S3
        const uploadDone = uploader.done();
        archive.pipe(zipStream);

        // SEQUENTIALLY (v1, temporal solution) adding files to the zip archive (concurrency is 1)
        for (const key of keys) {
            const url = await getSignedUrl(
                s3,
                new GetObjectCommand({ Bucket: bucket, Key: key }),
                { expiresIn: urlExpiresSec }
            );

            const res = await fetch(url);
            if (!res.ok || !res.body) {
                throw new Error(`Failed to GET ${key} via presigned URL: ${res.status} ${res.statusText}`);
            }

            const nodeStream = Readable.fromWeb(res.body);

            const entryDone = new Promise((resolve, reject) => {
                nodeStream.once("error", reject);
                nodeStream.once("end", resolve);
            });

            archive.append(nodeStream, { name: key });
            await entryDone;
        }

        const archiveFinished = settle(archive);

        // Wait: (1) Flushing archive buffer, (2) archive closed stream; (3) multipart upload finished.
        await Promise.all([archive.finalize(), archiveFinished, uploadDone]);

        return {
            message: "ZIP created",
            key: outputKey
        };
    } catch (err) {
        console.error(err);
        throw err;
    }
};

// old CMS versions send no region
function resolveStorage(region) {
    return region ? regionStorage(region) : defaultStorage();
}

async function regionStorage(region) {
    const settings = await getItem(REGION_SETTINGS_TABLE, { region: { S: region } });
    if (!settings) {
        throw new Error(`no storage settings for region '${region}'`);
    }

    const bucket = settings.bucket?.S;
    if (!bucket) {
        throw new Error(`region '${region}' has no bucket configured`);
    }

    const endpoint = settings.endpoint?.S;
    const accessKey = settings.accessKey?.S;
    const secretKey = settings.secretKey?.S;
    // native AWS regions use the lambda role, only custom endpoints need their own keys
    if (endpoint && (!accessKey || !secretKey)) {
        throw new Error(`region '${region}' has no credentials configured`);
    }

    console.log(`Using bucket '${bucket}' for region '${region}' (endpoint=${endpoint || "AWS default"}, signingRegion=${settings.signingRegion?.S || "us-east-1"})`);
    const s3 = new S3Client({
        region: settings.signingRegion?.S || "us-east-1",
        ...(accessKey && secretKey ? { credentials: { accessKeyId: accessKey, secretAccessKey: secretKey } } : {}),
        ...(endpoint ? { endpoint, forcePathStyle: settings.pathStyleAccess?.BOOL ?? false } : {})
    });
    return { s3, bucket };
}

function defaultStorage() {
    const bucket = process.env.S3_BUCKET;
    if (!bucket) {
        throw new Error("Server misconfiguration: S3_BUCKET environment variable is not set");
    }
    const s3 = new S3Client({ region: process.env.AWS_REGION || "us-east-1" });
    return { s3, bucket };
}

async function getItem(table, key) {
    const res = await ddb.send(new GetItemCommand({ TableName: table, Key: key }));
    return res.Item || null;
}

const settle = (emitter) =>
    new Promise((resolve, reject) => {
        emitter.once("error", reject);
        emitter.once("finish", resolve);
    });
