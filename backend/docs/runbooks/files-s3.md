# Runbook: the S3 bucket for files

One private bucket in `af-south-1` (Cape Town). The app is the only thing that reads or writes
it; nothing is ever served from S3 directly (decision F4).

## 1. Create the bucket

AWS console → S3 → Create bucket:

- Name: `sobola-rent-files-prod` (names are global; add a suffix if taken)
- Region: **Africa (Cape Town) af-south-1** (enable the region on the account first if needed)
- Object Ownership: **ACLs disabled**
- **Block all public access: ON** (all four boxes)
- Default encryption: **SSE-S3**; Bucket Key: enabled
- Versioning: **enabled** (an accidental or malicious delete stays recoverable), then add a
  lifecycle rule: *noncurrent versions expire after 30 days*.

## 2. Give the app access (least privilege)

Best: give the EC2 instance an **IAM role** with the policy below and leave `S3_ACCESS_KEY_ID`
empty. Otherwise create an IAM user with only this policy and use its access key.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Sid": "SobolaFilesObjects",
      "Effect": "Allow",
      "Action": ["s3:PutObject", "s3:GetObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::sobola-rent-files-prod/*"
    },
    {
      "Sid": "SobolaFilesBucket",
      "Effect": "Allow",
      "Action": "s3:ListBucket",
      "Resource": "arn:aws:s3:::sobola-rent-files-prod"
    }
  ]
}
```

`ListBucket` lets a missing object answer "not found" rather than "access denied".

## 3. Configure the app

In `.env.prod`: `S3_BUCKET=sobola-rent-files-prod` and, without an instance role,
`S3_ACCESS_KEY_ID` / `S3_SECRET_ACCESS_KEY`. Set `FILE_ENCRYPTION_KEY` and store a copy in the
password manager: sealed identity documents can never be opened without it.

## 4. Check

Sign in, upload a profile photo, open its link. In the S3 console the object appears under
`profile-photo/<year>/<month>/<id>/main`; a KYC document's object is unreadable (sealed).
